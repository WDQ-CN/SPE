package com.spe.context.finance.internal;

import com.spe.common.page.PageQuery;
import com.spe.common.page.PageResult;
import com.spe.common.web.BizException;
import com.spe.common.web.ErrorCode;
import com.spe.context.masterdata.api.CompanyBrief;
import com.spe.context.masterdata.api.MasterDataQueryFacade;
import com.spe.context.system.api.AuditAction;
import com.spe.context.system.api.AuditFacade;
import com.spe.context.system.api.AuditTargetType;
import com.spe.context.system.api.DataScope;
import com.spe.context.system.api.DataScopeFacade;
import com.spe.context.system.api.DataScopeType;
import com.spe.context.system.api.UserBrief;
import com.spe.context.system.api.UserQueryFacade;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 费用报销（V1065；docs/erp/34 FIN-013）。
 *
 * <p>提交时按费用发生日校验预算；审批人不得是报销人，审批通过后在同一事务内回写预算实际发生并
 * 生成凭证（借费用、贷应付/银行）；映射缺失或预算不足都会回滚审批。仅本位币。
 */
@Service
@RequiredArgsConstructor
public class ExpenseClaimService {

  private final ExpenseClaimMapper claimMapper;
  private final BudgetService budgetService;
  private final JournalPostingService postingService;
  private final MasterDataQueryFacade masterDataQueryFacade;
  private final UserQueryFacade userQueryFacade;
  private final DataScopeFacade dataScopeFacade;
  private final AuditFacade auditFacade;

  @Transactional(readOnly = true)
  public PageResult<ExpenseClaimView> page(
      int page,
      int size,
      Long companyId,
      String status,
      String keyword,
      long operatorId) {
    DataScope scope = dataScopeFacade.scopeOf(operatorId);
    if (!scope.isAll() && companyId != null && !scope.allowsCompany(companyId)) {
      throw new BizException(ErrorCode.DATA_SCOPE_DENIED);
    }
    Long effectiveCompany = scope.enforceCompany(companyId);
    Long scopePlant = scope.enforcePlant();
    PageQuery query = PageQuery.of(page, size);
    ExpenseClaimStatus parsed = parseStatus(status);
    String like = normalizeKeyword(keyword);
    List<ExpenseClaim> rows =
        claimMapper.findPage(
            effectiveCompany, scopePlant, parsed, like, query.offset(), query.size());
    Map<Long, String> names = claimantNames(rows);
    return PageResult.of(
        rows.stream().map(row -> view(row, names.get(row.getClaimantId()))).toList(),
        claimMapper.countBy(effectiveCompany, scopePlant, parsed, like),
        query.page(),
        query.size());
  }

  @Transactional(readOnly = true)
  public ExpenseClaimView detail(long id, long operatorId) {
    ExpenseClaim claim = load(id);
    ensureVisible(claim, operatorId);
    return view(claim, claimantName(claim.getClaimantId()));
  }

  @Transactional
  public ExpenseClaimView create(
      long operatorId,
      long companyId,
      Long plantId,
      String category,
      BigDecimal amount,
      String currency,
      LocalDate expenseDate,
      String description) {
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
    ExpenseCategory parsedCategory = parseCategory(category);
    BigDecimal normalizedAmount = money(amount);
    if (normalizedAmount == null || normalizedAmount.signum() <= 0) {
      throw new BizException(ErrorCode.EXPENSE_CLAIM_INVALID, "报销金额必须大于 0");
    }
    String normalizedCurrency =
        currency == null || currency.isBlank() ? company.baseCurrency() : currency.trim().toUpperCase();
    if (!company.baseCurrency().equalsIgnoreCase(normalizedCurrency)) {
      throw new BizException(ErrorCode.EXPENSE_CLAIM_INVALID, "费用报销仅支持公司本位币");
    }
    if (expenseDate == null) {
      throw new BizException(ErrorCode.EXPENSE_CLAIM_INVALID, "费用发生日不能为空");
    }
    ExpenseClaim claim = new ExpenseClaim();
    claim.setClaimNo(FinanceSupport.docNo("EXP"));
    claim.setCompanyId(companyId);
    claim.setPlantId(normalizedPlant);
    claim.setClaimantId(operatorId);
    claim.setCategory(parsedCategory);
    claim.setAmount(normalizedAmount);
    claim.setCurrency(normalizedCurrency);
    claim.setExpenseDate(expenseDate);
    claim.setDescription(normalizeDescription(description));
    claim.setStatus(ExpenseClaimStatus.DRAFT);
    claim.setVersion(0);
    claimMapper.insert(claim);
    auditFacade.record(
        AuditAction.EXPENSE_CLAIM_CREATE,
        AuditTargetType.EXPENSE_CLAIM,
        claim.getId(),
        detail(claim));
    return view(claim, claimantName(operatorId));
  }

  @Transactional
  public ExpenseClaimView submit(long id, long operatorId, int version) {
    ExpenseClaim claim = lock(id);
    ensureWritableScope(dataScopeFacade.scopeOf(operatorId), claim.getCompanyId(), claim.getPlantId());
    if (claim.getClaimantId() != operatorId) {
      throw new BizException(ErrorCode.EXPENSE_CLAIM_STATUS_INVALID, "仅报销人可提交");
    }
    if (claim.getStatus() != ExpenseClaimStatus.DRAFT) {
      throw new BizException(ErrorCode.EXPENSE_CLAIM_STATUS_INVALID);
    }
    budgetService.checkExpenseBudget(
        claim.getCompanyId(),
        claim.getPlantId(),
        claim.getCurrency(),
        claim.getAmount(),
        claim.getExpenseDate());
    if (claimMapper.markSubmitted(id, version, LocalDateTime.now(ZoneOffset.UTC)) == 0) {
      throw new BizException(ErrorCode.CONCURRENT_CONFLICT);
    }
    auditFacade.record(
        AuditAction.EXPENSE_CLAIM_SUBMIT,
        AuditTargetType.EXPENSE_CLAIM,
        id,
        detail(claim));
    return view(load(id));
  }

  @Transactional
  public ExpenseClaimView approve(long id, long operatorId, int version) {
    ExpenseClaim claim = lock(id);
    // 审批是写操作：必须落在可写范围（PLANT 用户不能审批公司级单），不能只看“可见”
    ensureWritableScope(
        dataScopeFacade.scopeOf(operatorId), claim.getCompanyId(), claim.getPlantId());
    if (claim.getStatus() != ExpenseClaimStatus.SUBMITTED) {
      throw new BizException(ErrorCode.EXPENSE_CLAIM_STATUS_INVALID, "仅已提交的报销单可审批");
    }
    if (claim.getClaimantId() == operatorId) {
      throw new BizException(ErrorCode.EXPENSE_CLAIM_SOD);
    }
    if (claimMapper.markApproved(
            id, operatorId, LocalDateTime.now(ZoneOffset.UTC), version)
        == 0) {
      throw new BizException(ErrorCode.CONCURRENT_CONFLICT);
    }
    budgetService.recordExpenseActual(
        claim.getCompanyId(),
        claim.getPlantId(),
        claim.getCurrency(),
        claim.getAmount(),
        claim.getExpenseDate());
    postingService.postExpenseClaim(
        claim.getId(),
        claim.getCompanyId(),
        claim.getCategory().name(),
        claim.getExpenseDate(),
        claim.getCurrency(),
        claim.getAmount(),
        claim.getDescription());
    auditFacade.record(
        AuditAction.EXPENSE_CLAIM_APPROVE,
        AuditTargetType.EXPENSE_CLAIM,
        id,
        detail(claim));
    return view(load(id));
  }

  @Transactional
  public ExpenseClaimView reject(long id, long operatorId, String reason, int version) {
    String normalizedReason = normalizeReason(reason);
    ExpenseClaim claim = lock(id);
    ensureWritableScope(
        dataScopeFacade.scopeOf(operatorId), claim.getCompanyId(), claim.getPlantId());
    if (claim.getStatus() != ExpenseClaimStatus.SUBMITTED) {
      throw new BizException(ErrorCode.EXPENSE_CLAIM_STATUS_INVALID, "仅已提交的报销单可驳回");
    }
    if (claim.getClaimantId() == operatorId) {
      throw new BizException(ErrorCode.EXPENSE_CLAIM_SOD);
    }
    if (claimMapper.markRejected(id, normalizedReason, version) == 0) {
      throw new BizException(ErrorCode.CONCURRENT_CONFLICT);
    }
    Map<String, Object> detail = detail(claim);
    detail.put("reason", normalizedReason);
    auditFacade.record(
        AuditAction.EXPENSE_CLAIM_REJECT, AuditTargetType.EXPENSE_CLAIM, id, detail);
    return view(load(id));
  }

  @Transactional
  public ExpenseClaimView cancel(long id, long operatorId, int version) {
    ExpenseClaim claim = lock(id);
    ensureVisible(claim, operatorId);
    if (claim.getClaimantId() != operatorId) {
      throw new BizException(ErrorCode.EXPENSE_CLAIM_STATUS_INVALID, "仅报销人可取消");
    }
    if (claimMapper.markCanceled(id, version) == 0) {
      throw new BizException(ErrorCode.EXPENSE_CLAIM_STATUS_INVALID);
    }
    auditFacade.record(
        AuditAction.EXPENSE_CLAIM_CANCEL,
        AuditTargetType.EXPENSE_CLAIM,
        id,
        detail(claim));
    return view(load(id));
  }

  private ExpenseClaim load(long id) {
    return claimMapper
        .findById(id)
        .orElseThrow(() -> new BizException(ErrorCode.EXPENSE_CLAIM_NOT_FOUND));
  }

  private ExpenseClaim lock(long id) {
    return claimMapper
        .lockById(id)
        .orElseThrow(() -> new BizException(ErrorCode.EXPENSE_CLAIM_NOT_FOUND));
  }

  private void ensureVisible(ExpenseClaim claim, long operatorId) {
    DataScope scope = dataScopeFacade.scopeOf(operatorId);
    if (!scope.allowsCompany(claim.getCompanyId())) {
      throw new BizException(ErrorCode.DATA_SCOPE_DENIED);
    }
    if (claim.getPlantId() > 0 && !scope.allowsPlant(claim.getCompanyId(), claim.getPlantId())) {
      throw new BizException(ErrorCode.DATA_SCOPE_DENIED);
    }
  }

  private void ensureWritableScope(DataScope scope, long companyId, long plantId) {
    if (!scope.allowsCompany(companyId)) {
      throw new BizException(ErrorCode.DATA_SCOPE_DENIED);
    }
    if (plantId == 0) {
      if (!scope.isAll() && scope.type() != DataScopeType.COMPANY) {
        throw new BizException(ErrorCode.DATA_SCOPE_DENIED, "仅公司级范围可提交公司级报销");
      }
      return;
    }
    if (!scope.allowsPlant(companyId, plantId)) {
      throw new BizException(ErrorCode.DATA_SCOPE_DENIED);
    }
  }

  private ExpenseClaimView view(ExpenseClaim claim) {
    return view(claim, claimantName(claim.getClaimantId()));
  }

  private static ExpenseClaimView view(ExpenseClaim claim, String claimantName) {
    return new ExpenseClaimView(
        claim.getId(),
        claim.getClaimNo(),
        claim.getCompanyId(),
        claim.getPlantId(),
        claim.getClaimantId(),
        claimantName,
        claim.getCategory(),
        claim.getAmount(),
        claim.getCurrency(),
        claim.getExpenseDate(),
        claim.getDescription(),
        claim.getStatus(),
        claim.getSubmittedAt(),
        claim.getApprovedBy(),
        claim.getApprovedAt(),
        claim.getRejectReason(),
        claim.getVersion(),
        claim.getCreatedAt());
  }

  private Map<Long, String> claimantNames(List<ExpenseClaim> rows) {
    return userQueryFacade
        .findByIds(rows.stream().map(ExpenseClaim::getClaimantId).distinct().toList())
        .stream()
        .collect(Collectors.toMap(UserBrief::id, UserBrief::name, (left, right) -> left));
  }

  private String claimantName(long userId) {
    return userQueryFacade.findById(userId).map(UserBrief::name).orElse(null);
  }

  private static Map<String, Object> detail(ExpenseClaim claim) {
    Map<String, Object> detail = new LinkedHashMap<>();
    detail.put("claimNo", claim.getClaimNo());
    detail.put("companyId", claim.getCompanyId());
    detail.put("plantId", claim.getPlantId());
    detail.put("category", claim.getCategory());
    detail.put("amount", claim.getAmount());
    detail.put("currency", claim.getCurrency());
    return detail;
  }

  private static ExpenseCategory parseCategory(String value) {
    try {
      return ExpenseCategory.valueOf(value.trim().toUpperCase());
    } catch (Exception ex) {
      throw new BizException(ErrorCode.EXPENSE_CLAIM_INVALID, "费用类别不合法：" + value);
    }
  }

  private static ExpenseClaimStatus parseStatus(String value) {
    if (value == null || value.isBlank()) {
      return null;
    }
    try {
      return ExpenseClaimStatus.valueOf(value.trim().toUpperCase());
    } catch (IllegalArgumentException ex) {
      throw new BizException(ErrorCode.EXPENSE_CLAIM_INVALID, "报销状态不合法：" + value);
    }
  }

  private static String normalizeKeyword(String value) {
    return value == null || value.isBlank() ? null : value.trim();
  }

  private static String normalizeDescription(String value) {
    if (value == null || value.isBlank()) {
      return null;
    }
    String trimmed = value.trim();
    return trimmed.length() > 255 ? trimmed.substring(0, 255) : trimmed;
  }

  private static String normalizeReason(String value) {
    if (value == null || value.isBlank()) {
      throw new BizException(ErrorCode.EXPENSE_CLAIM_INVALID, "驳回原因不能为空");
    }
    String trimmed = value.trim();
    if (trimmed.length() > 255) {
      throw new BizException(ErrorCode.EXPENSE_CLAIM_INVALID, "驳回原因不得超过 255 字");
    }
    return trimmed;
  }

  private static BigDecimal money(BigDecimal value) {
    return value == null ? null : value.setScale(4, RoundingMode.HALF_UP);
  }
}
