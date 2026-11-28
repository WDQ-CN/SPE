package com.spe.context.finance.internal;

import com.spe.common.page.PageQuery;
import com.spe.common.page.PageResult;
import com.spe.common.web.BizException;
import com.spe.common.web.ErrorCode;
import com.spe.context.masterdata.api.CompanyBrief;
import com.spe.context.masterdata.api.MasterDataQueryFacade;
import com.spe.context.procurement.api.ProcurementBudgetGuard;
import com.spe.context.system.api.AuditAction;
import com.spe.context.system.api.AuditFacade;
import com.spe.context.system.api.AuditTargetType;
import com.spe.context.system.api.DataScope;
import com.spe.context.system.api.DataScopeFacade;
import com.spe.context.system.api.DataScopeType;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 预算控制（V1063；docs/erp/32 P2P-014、34 FIN-013）。
 *
 * <p>按公司/工厂/自然月维护预算；PO 审批占用承诺，取消释放。无预算行视为不控制（渐进启用）。
 * 占用与释放都在预算行锁内完成，SQL 条件再兜底一次，避免并发审批透支。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BudgetService implements ProcurementBudgetGuard {

  private static final String SOURCE_PURCHASE_ORDER = "PURCHASE_ORDER";
  private static final String BUDGET_OVERRIDE_REASON_REQUIRED = "超预算放行必须填写原因";

  private final BudgetMapper budgetMapper;
  private final BudgetCommitmentMapper commitmentMapper;
  private final MasterDataQueryFacade masterDataQueryFacade;
  private final DataScopeFacade dataScopeFacade;
  private final AuditFacade auditFacade;

  @Transactional(readOnly = true)
  public PageResult<BudgetView> page(
      int page,
      int size,
      Long companyId,
      Long plantId,
      Integer year,
      Integer month,
      long operatorId) {
    DataScope scope = dataScopeFacade.scopeOf(operatorId);
    if (!scope.isAll() && companyId != null && !scope.allowsCompany(companyId)) {
      throw new BizException(ErrorCode.DATA_SCOPE_DENIED);
    }
    Long effectiveCompany = scope.enforceCompany(companyId);
    Long scopePlant = scope.enforcePlant();
    if (plantId != null && scopePlant != null && !plantId.equals(scopePlant)) {
      throw new BizException(ErrorCode.DATA_SCOPE_DENIED);
    }
    validatePeriod(year, month);
    PageQuery query = PageQuery.of(page, size);
    List<Budget> rows =
        budgetMapper.findPage(
            effectiveCompany,
            scopePlant,
            plantId,
            year,
            month,
            query.offset(),
            query.size());
    return PageResult.of(
        rows.stream().map(BudgetService::view).toList(),
        budgetMapper.countBy(effectiveCompany, scopePlant, plantId, year, month),
        query.page(),
        query.size());
  }

  @Transactional
  public BudgetView create(
      long operatorId,
      long companyId,
      Long plantId,
      int year,
      int month,
      BigDecimal amount) {
    DataScope scope = dataScopeFacade.scopeOf(operatorId);
    long normalizedPlant = plantId == null ? 0 : plantId;
    ensureWritableScope(scope, companyId, normalizedPlant);
    CompanyBrief company =
        masterDataQueryFacade
            .findCompany(companyId)
            .filter(CompanyBrief::active)
            .orElseThrow(() -> new BizException(ErrorCode.COMPANY_NOT_FOUND));
    if (normalizedPlant > 0) {
      masterDataQueryFacade
          .findPlant(normalizedPlant)
          .filter(plant -> plant.active() && plant.companyId() == company.id())
          .orElseThrow(() -> new BizException(ErrorCode.PLANT_NOT_FOUND));
    }
    validatePeriod(year, month);
    BigDecimal normalizedAmount = money(amount);
    if (normalizedAmount == null || normalizedAmount.signum() < 0) {
      throw new BizException(ErrorCode.BUDGET_AMOUNT_INVALID, "预算金额不能为负");
    }
    Budget budget = new Budget();
    budget.setCompanyId(companyId);
    budget.setPlantId(normalizedPlant);
    budget.setFiscalYear(year);
    budget.setFiscalMonth(month);
    budget.setBudgetAmount(normalizedAmount);
    budget.setCommittedAmount(BigDecimal.ZERO);
    budget.setActualAmount(BigDecimal.ZERO);
    budget.setStatus(BudgetStatus.ACTIVE);
    budget.setVersion(0);
    budget.setCreatedBy(operatorId);
    try {
      budgetMapper.insert(budget);
    } catch (DuplicateKeyException ex) {
      throw new BizException(ErrorCode.BUDGET_AMOUNT_INVALID, "同一公司/工厂/期间预算已存在");
    }
    auditFacade.record(
        AuditAction.BUDGET_CREATE,
        AuditTargetType.BUDGET,
        budget.getId(),
        Map.of(
            "companyId", companyId,
            "plantId", normalizedPlant,
            "period", periodOf(year, month),
            "amount", normalizedAmount));
    return view(budget);
  }

  @Transactional
  public BudgetView update(long operatorId, long id, BigDecimal amount, int version) {
    Budget budget =
        budgetMapper
            .lockById(id)
            .orElseThrow(() -> new BizException(ErrorCode.BUDGET_NOT_FOUND));
    ensureManageable(budget, operatorId);
    if (budget.getStatus() != BudgetStatus.ACTIVE) {
      throw new BizException(ErrorCode.BUDGET_STATUS_INVALID, "仅启用中的预算可调整");
    }
    BigDecimal normalizedAmount = money(amount);
    if (normalizedAmount == null
        || normalizedAmount.signum() < 0
        || normalizedAmount.compareTo(budget.getCommittedAmount().add(budget.getActualAmount()))
            < 0) {
      throw new BizException(
          ErrorCode.BUDGET_AMOUNT_INVALID, "预算金额不能为负且不得低于已占用 + 已发生");
    }
    if (budgetMapper.updateAmount(id, normalizedAmount, version) == 0) {
      throw new BizException(ErrorCode.CONCURRENT_CONFLICT);
    }
    Map<String, Object> detail = new LinkedHashMap<>();
    detail.put("before", budget.getBudgetAmount());
    detail.put("after", normalizedAmount);
    detail.put("period", periodOf(budget.getFiscalYear(), budget.getFiscalMonth()));
    auditFacade.record(AuditAction.BUDGET_UPDATE, AuditTargetType.BUDGET, id, detail);
    budget.setBudgetAmount(normalizedAmount);
    budget.setVersion(budget.getVersion() + 1);
    return view(budget);
  }

  @Transactional
  public BudgetView close(long operatorId, long id, int version) {
    Budget budget =
        budgetMapper
            .lockById(id)
            .orElseThrow(() -> new BizException(ErrorCode.BUDGET_NOT_FOUND));
    ensureManageable(budget, operatorId);
    if (budget.getStatus() != BudgetStatus.ACTIVE) {
      throw new BizException(ErrorCode.BUDGET_STATUS_INVALID);
    }
    if (budgetMapper.markClosed(id, version) == 0) {
      throw new BizException(ErrorCode.CONCURRENT_CONFLICT);
    }
    auditFacade.record(
        AuditAction.BUDGET_CLOSE,
        AuditTargetType.BUDGET,
        id,
        Map.of(
            "period", periodOf(budget.getFiscalYear(), budget.getFiscalMonth()),
            "budget", budget.getBudgetAmount(),
            "committed", budget.getCommittedAmount()));
    budget.setStatus(BudgetStatus.CLOSED);
    budget.setVersion(budget.getVersion() + 1);
    return view(budget);
  }

  @Override
  @Transactional
  public void checkRequisitionBudget(
      long companyId, String currency, BigDecimal amount, LocalDate date) {
    BigDecimal normalized = money(amount);
    if (normalized == null || normalized.signum() <= 0) {
      return;
    }
    if (!isBaseCurrency(companyId, currency)) {
      return;
    }
    LocalDate effectiveDate = date == null ? LocalDate.now(ZoneOffset.UTC) : date;
    Budget budget =
        budgetMapper
            .lockEffective(
                companyId, 0, effectiveDate.getYear(), effectiveDate.getMonthValue())
            .orElse(null);
    if (budget == null) {
      return;
    }
    if (normalized.compareTo(view(budget).availableAmount()) > 0) {
      throw new BizException(
          ErrorCode.BUDGET_EXCEEDED,
          "公司预算不足（可用 " + view(budget).availableAmount() + "，本次 " + normalized + "）");
    }
  }

  /** 费用报销提交前预检：按公司/工厂有效预算判断可用额。 */
  @Transactional
  public void checkExpenseBudget(
      long companyId, long plantId, String currency, BigDecimal amount, LocalDate date) {
    BigDecimal normalized = money(amount);
    if (normalized == null || normalized.signum() <= 0 || !isBaseCurrency(companyId, currency)) {
      return;
    }
    LocalDate effectiveDate = date == null ? LocalDate.now(ZoneOffset.UTC) : date;
    Budget budget =
        budgetMapper
            .lockEffective(companyId, plantId, effectiveDate.getYear(), effectiveDate.getMonthValue())
            .orElse(null);
    if (budget == null) {
      return;
    }
    BigDecimal available = view(budget).availableAmount();
    if (normalized.compareTo(available) > 0) {
      throw new BizException(
          ErrorCode.BUDGET_EXCEEDED,
          "预算不足（可用 " + available + "，本次报销 " + normalized + "）");
    }
  }

  /** 费用报销审批：写入实际发生额；无预算行或非本位币返回 false。 */
  @Transactional
  public boolean recordExpenseActual(
      long companyId, long plantId, String currency, BigDecimal amount, LocalDate date) {
    BigDecimal normalized = money(amount);
    if (normalized == null || normalized.signum() <= 0 || !isBaseCurrency(companyId, currency)) {
      return false;
    }
    LocalDate effectiveDate = date == null ? LocalDate.now(ZoneOffset.UTC) : date;
    Budget budget =
        budgetMapper
            .lockEffective(companyId, plantId, effectiveDate.getYear(), effectiveDate.getMonthValue())
            .orElse(null);
    if (budget == null) {
      return false;
    }
    BigDecimal available = view(budget).availableAmount();
    if (normalized.compareTo(available) > 0
        || budgetMapper.addActualWithinBudget(budget.getId(), normalized) == 0) {
      throw new BizException(ErrorCode.BUDGET_EXCEEDED, "预算不足或已被并发占用");
    }
    return true;
  }

  @Override
  @Transactional
  public boolean commitPurchaseOrderBudget(
      long companyId,
      long plantId,
      long purchaseOrderId,
      String currency,
      BigDecimal amount,
      LocalDate date,
      boolean override,
      String overrideReason,
      long operatorId) {
    BigDecimal normalized = money(amount);
    if (normalized == null || normalized.signum() <= 0) {
      return false;
    }
    if (!isBaseCurrency(companyId, currency)) {
      return false;
    }
    BudgetCommitment existing =
        commitmentMapper.findBySource(SOURCE_PURCHASE_ORDER, purchaseOrderId).orElse(null);
    if (existing != null) {
      if (existing.getStatus() == BudgetCommitmentStatus.ACTIVE) {
        return true;
      }
      throw new BizException(ErrorCode.BUDGET_STATUS_INVALID, "该订单的预算占用已释放");
    }
    LocalDate effectiveDate = date == null ? LocalDate.now(ZoneOffset.UTC) : date;
    Budget budget =
        budgetMapper
            .lockEffective(
                companyId, plantId, effectiveDate.getYear(), effectiveDate.getMonthValue())
            .orElse(null);
    if (budget == null) {
      return false;
    }
    BigDecimal available = view(budget).availableAmount();
    boolean exceeds = normalized.compareTo(available) > 0;
    String reason = overrideReason == null ? null : overrideReason.trim();
    if (exceeds && !override) {
      throw new BizException(
          ErrorCode.BUDGET_EXCEEDED,
          "预算不足（可用 " + available + "，订单 " + normalized + "），需调整预算或特批");
    }
    if (exceeds && (reason == null || reason.isEmpty())) {
      throw new BizException(ErrorCode.BUDGET_OVERRIDE_REASON_REQUIRED, BUDGET_OVERRIDE_REASON_REQUIRED);
    }
    if (reason != null && reason.length() > 255) {
      throw new BizException(ErrorCode.BUDGET_OVERRIDE_REASON_REQUIRED, "放行原因不得超过 255 字");
    }
    int updated =
        override
            ? budgetMapper.addCommitted(budget.getId(), normalized)
            : budgetMapper.addCommittedWithinBudget(budget.getId(), normalized);
    if (updated == 0) {
      throw new BizException(ErrorCode.BUDGET_EXCEEDED, "预算不足或已被并发占用");
    }
    BudgetCommitment commitment = new BudgetCommitment();
    commitment.setBudgetId(budget.getId());
    commitment.setSourceType(SOURCE_PURCHASE_ORDER);
    commitment.setSourceId(purchaseOrderId);
    commitment.setAmount(normalized);
    commitment.setStatus(BudgetCommitmentStatus.ACTIVE);
    try {
      commitmentMapper.insert(commitment);
    } catch (DuplicateKeyException ex) {
      throw new BizException(ErrorCode.BUDGET_STATUS_INVALID, "预算占用已存在");
    }
    if (exceeds) {
      log.warn(
          "PO#{} 超预算放行：预算 {}/{} plant={} 可用 {}，订单 {}，操作人 {}，原因 {}",
          purchaseOrderId,
          budget.getFiscalYear(),
          budget.getFiscalMonth(),
          plantId,
          available,
          normalized,
          operatorId,
          reason);
    }
    return true;
  }

  @Override
  @Transactional
  public void releasePurchaseOrderBudget(long purchaseOrderId) {
    BudgetCommitment commitment =
        commitmentMapper.findBySource(SOURCE_PURCHASE_ORDER, purchaseOrderId).orElse(null);
    if (commitment == null || commitment.getStatus() == BudgetCommitmentStatus.RELEASED) {
      return;
    }
    if (budgetMapper.subtractCommitted(commitment.getBudgetId(), commitment.getAmount()) == 0) {
      throw new BizException(ErrorCode.BUDGET_STATUS_INVALID, "预算占用余额不一致，释放失败");
    }
    if (commitmentMapper.markReleased(
            commitment.getId(), java.time.LocalDateTime.now(ZoneOffset.UTC))
        == 0) {
      throw new BizException(ErrorCode.BUDGET_STATUS_INVALID, "预算占用已释放");
    }
  }

  private void ensureWritableScope(DataScope scope, long companyId, long plantId) {
    if (!scope.allowsCompany(companyId)) {
      throw new BizException(ErrorCode.DATA_SCOPE_DENIED);
    }
    if (plantId == 0) {
      if (!scope.isAll() && scope.type() != DataScopeType.COMPANY) {
        throw new BizException(ErrorCode.DATA_SCOPE_DENIED, "仅公司级范围可维护公司级预算");
      }
      return;
    }
    if (!scope.allowsPlant(companyId, plantId)) {
      throw new BizException(ErrorCode.DATA_SCOPE_DENIED);
    }
  }

  private void ensureManageable(Budget budget, long operatorId) {
    DataScope scope = dataScopeFacade.scopeOf(operatorId);
    if (!scope.allowsCompany(budget.getCompanyId())) {
      throw new BizException(ErrorCode.DATA_SCOPE_DENIED);
    }
    if (budget.getPlantId() == 0) {
      if (!scope.isAll() && scope.type() != DataScopeType.COMPANY) {
        throw new BizException(ErrorCode.DATA_SCOPE_DENIED, "仅公司级范围可维护公司级预算");
      }
      return;
    }
    if (!scope.allowsPlant(budget.getCompanyId(), budget.getPlantId())) {
      throw new BizException(ErrorCode.DATA_SCOPE_DENIED);
    }
  }

  static BudgetView view(Budget budget) {
    BigDecimal available =
        budget
            .getBudgetAmount()
            .subtract(budget.getCommittedAmount())
            .subtract(budget.getActualAmount());
    return new BudgetView(
        budget.getId(),
        budget.getCompanyId(),
        budget.getPlantId(),
        budget.getFiscalYear(),
        budget.getFiscalMonth(),
        budget.getBudgetAmount(),
        budget.getCommittedAmount(),
        budget.getActualAmount(),
        available,
        budget.getStatus().name(),
        budget.getVersion(),
        budget.getCreatedAt());
  }

  private static String periodOf(int year, int month) {
    return String.format("%04d-%02d", year, month);
  }

  private static void validatePeriod(Integer year, Integer month) {
    if (year != null && (year < 2000 || year > 2100)) {
      throw new BizException(ErrorCode.BUDGET_AMOUNT_INVALID, "预算年度必须在 2000~2100");
    }
    if (month != null && (month < 1 || month > 12)) {
      throw new BizException(ErrorCode.BUDGET_AMOUNT_INVALID, "预算月份必须在 1~12");
    }
    if (year == null ^ month == null) {
      throw new BizException(ErrorCode.BUDGET_AMOUNT_INVALID, "预算年度与月份必须同时提供");
    }
  }

  /** 预算只控制本位币采购；外币在汇率折算落地前不占用，避免把外币数当本位币。 */
  private boolean isBaseCurrency(long companyId, String currency) {
    CompanyBrief company =
        masterDataQueryFacade
            .findCompany(companyId)
            .orElseThrow(() -> new BizException(ErrorCode.COMPANY_NOT_FOUND));
    if (company.baseCurrency().equalsIgnoreCase(currency)) {
      return true;
    }
    log.info("公司 {} 币种 {} 非本位币 {}，暂不纳入预算控制", companyId, currency, company.baseCurrency());
    return false;
  }

  private static BigDecimal money(BigDecimal value) {
    return value == null ? null : value.setScale(4, RoundingMode.HALF_UP);
  }
}
