package com.spe.context.finance.internal;

import com.spe.common.page.PageQuery;
import com.spe.common.page.PageResult;
import com.spe.common.web.BizException;
import com.spe.common.web.ErrorCode;
import com.spe.context.masterdata.api.CompanyBrief;
import com.spe.context.masterdata.api.MasterDataQueryFacade;
import com.spe.context.procurement.api.PaidPaymentBrief;
import com.spe.context.procurement.api.PaymentQueryFacade;
import com.spe.context.sales.api.CustomerReceiptQueryFacade;
import com.spe.context.sales.api.PaidReceiptBrief;
import com.spe.context.system.api.AuditAction;
import com.spe.context.system.api.AuditFacade;
import com.spe.context.system.api.AuditTargetType;
import com.spe.context.system.api.DataScope;
import com.spe.context.system.api.DataScopeFacade;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 银行对账单与匹配（V1068；docs/erp/34 FIN-016）。
 *
 * <p>流水方向 OUT 匹配已付款申请、IN 匹配客户收款；手动/自动匹配都校验公司、币种、金额与一对一
 * 唯一性。关闭对账单后不可再匹配，未达项保留在流水中供后续调节。
 */
@Service
@RequiredArgsConstructor
public class BankReconciliationService {

  private final BankStatementMapper statementMapper;
  private final BankStatementLineMapper lineMapper;
  private final PaymentQueryFacade paymentQueryFacade;
  private final CustomerReceiptQueryFacade receiptQueryFacade;
  private final MasterDataQueryFacade masterDataQueryFacade;
  private final DataScopeFacade dataScopeFacade;
  private final AuditFacade auditFacade;

  @Transactional
  public BankStatementView create(
      long operatorId,
      long companyId,
      String accountName,
      String currency,
      LocalDate periodStart,
      LocalDate periodEnd,
      BigDecimal openingBalance,
      BigDecimal closingBalance,
      List<LineCommand> commands) {
    ensureCompany(companyId, operatorId);
    CompanyBrief company =
        masterDataQueryFacade
            .findCompany(companyId)
            .filter(CompanyBrief::active)
            .orElseThrow(() -> new BizException(ErrorCode.COMPANY_NOT_FOUND));
    if (accountName == null || accountName.isBlank()) {
      throw new BizException(ErrorCode.BANK_STATEMENT_INVALID, "银行账户名称不能为空");
    }
    String normalizedCurrency =
        currency == null || currency.isBlank() ? company.baseCurrency() : currency.trim().toUpperCase();
    if (!company.baseCurrency().equalsIgnoreCase(normalizedCurrency)) {
      throw new BizException(ErrorCode.BANK_STATEMENT_INVALID, "银行对账仅支持公司本位币");
    }
    if (periodStart == null || periodEnd == null || periodEnd.isBefore(periodStart)) {
      throw new BizException(ErrorCode.BANK_STATEMENT_INVALID, "对账期间不合法");
    }
    if (openingBalance == null || closingBalance == null) {
      throw new BizException(ErrorCode.BANK_STATEMENT_INVALID, "期初/期末余额不能为空");
    }
    if (commands == null || commands.isEmpty()) {
      throw new BizException(ErrorCode.BANK_STATEMENT_INVALID, "对账单至少需要一行流水");
    }
    BankStatement statement = new BankStatement();
    statement.setStatementNo(FinanceSupport.docNo("BS"));
    statement.setCompanyId(companyId);
    statement.setAccountName(accountName.trim());
    statement.setCurrency(normalizedCurrency);
    statement.setPeriodStart(periodStart);
    statement.setPeriodEnd(periodEnd);
    statement.setOpeningBalance(money(openingBalance));
    statement.setClosingBalance(money(closingBalance));
    statement.setStatus(BankStatementStatus.OPEN);
    statement.setCreatedBy(operatorId);
    statement.setVersion(0);
    statementMapper.insert(statement);
    int lineNo = 1;
    for (LineCommand command : commands) {
      BankStatementLine line = new BankStatementLine();
      line.setStatementId(statement.getId());
      line.setLineNo(lineNo++);
      if (command.txnDate() == null) {
        throw new BizException(ErrorCode.BANK_STATEMENT_INVALID, "流水交易日期不能为空");
      }
      if (command.txnDate().isBefore(periodStart) || command.txnDate().isAfter(periodEnd)) {
        throw new BizException(ErrorCode.BANK_STATEMENT_INVALID, "流水交易日期必须在对账期间内");
      }
      line.setTxnDate(command.txnDate());
      line.setDirection(parseDirection(command.direction()));
      BigDecimal amount = money(command.amount());
      if (amount.signum() <= 0) {
        throw new BizException(ErrorCode.BANK_STATEMENT_INVALID, "流水金额必须大于 0");
      }
      line.setAmount(amount);
      line.setReference(trimToNull(command.reference(), 128));
      line.setCounterparty(trimToNull(command.counterparty(), 128));
      line.setStatus(BankLineStatus.UNMATCHED);
      lineMapper.insert(line);
    }
    auditFacade.record(
        AuditAction.BANK_STATEMENT_CREATE,
        AuditTargetType.BANK_STATEMENT,
        statement.getId(),
        Map.of(
            "statementNo", statement.getStatementNo(),
            "companyId", companyId,
            "lines", commands.size()));
    return detail(statement.getId(), operatorId);
  }

  @Transactional(readOnly = true)
  public PageResult<BankStatementView> page(
      int page, int size, Long companyId, String status, long operatorId) {
    DataScope scope = dataScopeFacade.scopeOf(operatorId);
    if (!scope.isAll() && companyId != null && !scope.allowsCompany(companyId)) {
      throw new BizException(ErrorCode.DATA_SCOPE_DENIED);
    }
    Long effectiveCompany = scope.enforceCompany(companyId);
    PageQuery query = PageQuery.of(page, size);
    BankStatementStatus parsed = parseStatus(status);
    List<BankStatement> rows =
        statementMapper.findPage(effectiveCompany, parsed, query.offset(), query.size());
    Map<Long, List<BankStatementLine>> linesByStatement = new HashMap<>();
    if (!rows.isEmpty()) {
      for (BankStatementLine line :
          lineMapper.findByStatementIds(rows.stream().map(BankStatement::getId).toList())) {
        linesByStatement
            .computeIfAbsent(line.getStatementId(), ignored -> new ArrayList<>())
            .add(line);
      }
    }
    return PageResult.of(
        rows.stream()
            .map(row -> view(row, linesByStatement.getOrDefault(row.getId(), List.of())))
            .toList(),
        statementMapper.countBy(effectiveCompany, parsed),
        query.page(),
        query.size());
  }

  @Transactional(readOnly = true)
  public BankStatementView detail(long id, long operatorId) {
    BankStatement statement =
        statementMapper
            .findById(id)
            .orElseThrow(() -> new BizException(ErrorCode.BANK_STATEMENT_NOT_FOUND));
    ensureCompany(statement.getCompanyId(), operatorId);
    return view(statement, lineMapper.findByStatement(id));
  }

  @Transactional
  public BankStatementView match(
      long lineId, String targetType, long targetId, long operatorId) {
    BankStatementLine probe =
        lineMapper
            .findById(lineId)
            .orElseThrow(() -> new BizException(ErrorCode.BANK_STATEMENT_LINE_NOT_FOUND));
    // 锁顺序统一为「对账单头 → 行」，与 autoMatch 一致；反过来会与自动匹配并发时死锁
    BankStatement statement = lockOpenStatement(probe.getStatementId(), operatorId);
    BankStatementLine line =
        lineMapper
            .lockById(lineId)
            .orElseThrow(() -> new BizException(ErrorCode.BANK_STATEMENT_LINE_NOT_FOUND));
    if (line.getStatus() != BankLineStatus.UNMATCHED) {
      throw new BizException(ErrorCode.BANK_STATEMENT_LINE_INVALID, "流水已匹配");
    }
    BankLineMatchType parsed = parseMatchType(targetType);
    BankLineMatchType expected =
        line.getDirection() == BankLineDirection.OUT
            ? BankLineMatchType.PAYMENT
            : BankLineMatchType.RECEIPT;
    if (parsed != expected) {
      throw new BizException(ErrorCode.BANK_STATEMENT_LINE_INVALID, "流水方向与业务类型不匹配");
    }
    BigDecimal targetAmount = requireTarget(statement, line, parsed, targetId);
    if (line.getAmount().compareTo(targetAmount) != 0) {
      throw new BizException(ErrorCode.BANK_STATEMENT_LINE_INVALID, "流水金额与业务单据不一致");
    }
    markMatched(lineId, parsed, targetId, operatorId);
    auditFacade.record(
        AuditAction.BANK_STATEMENT_MATCH,
        AuditTargetType.BANK_STATEMENT,
        statement.getId(),
        Map.of("lineId", lineId, "type", parsed, "targetId", targetId));
    return detail(statement.getId(), operatorId);
  }

  @Transactional
  public BankStatementView unmatch(long lineId, long operatorId) {
    BankStatementLine probe =
        lineMapper
            .findById(lineId)
            .orElseThrow(() -> new BizException(ErrorCode.BANK_STATEMENT_LINE_NOT_FOUND));
    // 与 match/autoMatch 保持「头 → 行」的加锁顺序
    BankStatement statement = lockOpenStatement(probe.getStatementId(), operatorId);
    BankStatementLine line =
        lineMapper
            .lockById(lineId)
            .orElseThrow(() -> new BizException(ErrorCode.BANK_STATEMENT_LINE_NOT_FOUND));
    if (line.getStatus() != BankLineStatus.MATCHED || lineMapper.markUnmatched(lineId) == 0) {
      throw new BizException(ErrorCode.BANK_STATEMENT_LINE_INVALID);
    }
    auditFacade.record(
        AuditAction.BANK_STATEMENT_UNMATCH,
        AuditTargetType.BANK_STATEMENT,
        statement.getId(),
        Map.of("lineId", lineId));
    return detail(statement.getId(), operatorId);
  }

  @Transactional
  public BankStatementView autoMatch(long id, long operatorId) {
    BankStatement statement = lockOpenStatement(id, operatorId);
    List<BankStatementLine> lines = lineMapper.findByStatement(id);
    List<BankStatementLine> unmatched =
        lines.stream().filter(line -> line.getStatus() == BankLineStatus.UNMATCHED).toList();
    if (unmatched.isEmpty()) {
      return view(statement, lines);
    }
    LocalDate from = statement.getPeriodStart().minusDays(7);
    LocalDate to = statement.getPeriodEnd().plusDays(7);
    Map<String, List<Long>> payments = new HashMap<>();
    Map<String, List<Long>> receipts = new HashMap<>();
    for (PaidPaymentBrief payment :
        paymentQueryFacade.findPaidBetween(
            statement.getCompanyId(), statement.getCurrency(), from, to)) {
      payments.computeIfAbsent(key(payment.amount()), ignored -> new ArrayList<>()).add(payment.id());
    }
    for (PaidReceiptBrief receipt :
        receiptQueryFacade.findReceivedBetween(
            statement.getCompanyId(), statement.getCurrency(), from, to)) {
      receipts.computeIfAbsent(key(receipt.amount()), ignored -> new ArrayList<>()).add(receipt.id());
    }
    Set<Long> usedPayments = new HashSet<>();
    Set<Long> usedReceipts = new HashSet<>();
    for (BankStatementLine line : unmatched) {
      Map<String, List<Long>> candidates =
          line.getDirection() == BankLineDirection.OUT ? payments : receipts;
      Set<Long> used = line.getDirection() == BankLineDirection.OUT ? usedPayments : usedReceipts;
      List<Long> ids = candidates.getOrDefault(key(line.getAmount()), List.of());
      Long target = ids.stream().filter(id2 -> !used.contains(id2)).findFirst().orElse(null);
      if (target == null) {
        continue;
      }
      BankLineMatchType type =
          line.getDirection() == BankLineDirection.OUT
              ? BankLineMatchType.PAYMENT
              : BankLineMatchType.RECEIPT;
      // 目标被别的对账单占用（唯一键）时只跳过该候选，不能整批回滚；
      // 即便失败也标记 used，避免后续同额流水反复撞同一个键。
      used.add(target);
      tryMarkMatched(line.getId(), type, target, operatorId);
    }
    auditFacade.record(
        AuditAction.BANK_STATEMENT_MATCH,
        AuditTargetType.BANK_STATEMENT,
        id,
        Map.of("auto", true));
    return detail(id, operatorId);
  }

  @Transactional
  public BankStatementView close(long id, int version, long operatorId) {
    BankStatement statement = lockOpenStatement(id, operatorId);
    if (statementMapper.markClosed(id, version, LocalDateTime.now(ZoneOffset.UTC)) == 0) {
      throw new BizException(ErrorCode.CONCURRENT_CONFLICT);
    }
    auditFacade.record(
        AuditAction.BANK_STATEMENT_CLOSE,
        AuditTargetType.BANK_STATEMENT,
        id,
        Map.of("statementNo", statement.getStatementNo()));
    return detail(id, operatorId);
  }

  private BankStatement lockOpenStatement(long id, long operatorId) {
    BankStatement statement =
        statementMapper
            .lockById(id)
            .orElseThrow(() -> new BizException(ErrorCode.BANK_STATEMENT_NOT_FOUND));
    ensureCompany(statement.getCompanyId(), operatorId);
    if (statement.getStatus() != BankStatementStatus.OPEN) {
      throw new BizException(ErrorCode.BANK_STATEMENT_STATUS_INVALID);
    }
    return statement;
  }

  private BigDecimal requireTarget(
      BankStatement statement,
      BankStatementLine line,
      BankLineMatchType type,
      long targetId) {
    if (type == BankLineMatchType.PAYMENT) {
      return paymentQueryFacade
          .findPaid(targetId, statement.getCompanyId())
          .filter(payment -> statement.getCurrency().equalsIgnoreCase(payment.currency()))
          .map(PaidPaymentBrief::amount)
          .orElseThrow(
              () -> new BizException(ErrorCode.BANK_STATEMENT_LINE_INVALID, "付款记录不存在或未支付"));
    }
    return receiptQueryFacade
        .findReceived(targetId, statement.getCompanyId())
        .filter(receipt -> statement.getCurrency().equalsIgnoreCase(receipt.currency()))
        .map(PaidReceiptBrief::amount)
        .orElseThrow(
            () -> new BizException(ErrorCode.BANK_STATEMENT_LINE_INVALID, "收款记录不存在"));
  }

  private void markMatched(
      long lineId, BankLineMatchType type, long targetId, long operatorId) {
    if (!tryMarkMatched(lineId, type, targetId, operatorId)) {
      throw new BizException(
          ErrorCode.BANK_STATEMENT_LINE_INVALID, "该业务单据已被其他流水匹配或流水已变更");
    }
  }

  /** 返回是否真正写入；唯一键冲突/状态已变返回 false，由调用方决定跳过还是报错。 */
  private boolean tryMarkMatched(
      long lineId, BankLineMatchType type, long targetId, long operatorId) {
    try {
      return lineMapper.markMatched(
              lineId, type, targetId, operatorId, LocalDateTime.now(ZoneOffset.UTC))
          > 0;
    } catch (DuplicateKeyException ex) {
      return false;
    }
  }

  private void ensureCompany(long companyId, long operatorId) {
    if (!dataScopeFacade.scopeOf(operatorId).allowsCompany(companyId)) {
      throw new BizException(ErrorCode.DATA_SCOPE_DENIED);
    }
  }

  private static BankStatementView view(
      BankStatement statement, List<BankStatementLine> lines) {
    BigDecimal totalIn = BigDecimal.ZERO;
    BigDecimal totalOut = BigDecimal.ZERO;
    BigDecimal matchedIn = BigDecimal.ZERO;
    BigDecimal matchedOut = BigDecimal.ZERO;
    for (BankStatementLine line : lines) {
      if (line.getDirection() == BankLineDirection.IN) {
        totalIn = totalIn.add(line.getAmount());
        if (line.getStatus() == BankLineStatus.MATCHED) {
          matchedIn = matchedIn.add(line.getAmount());
        }
      } else {
        totalOut = totalOut.add(line.getAmount());
        if (line.getStatus() == BankLineStatus.MATCHED) {
          matchedOut = matchedOut.add(line.getAmount());
        }
      }
    }
    BigDecimal difference =
        money(
            statement
                .getOpeningBalance()
                .add(totalIn)
                .subtract(totalOut)
                .subtract(statement.getClosingBalance()));
    return new BankStatementView(
        statement.getId(),
        statement.getStatementNo(),
        statement.getCompanyId(),
        statement.getAccountName(),
        statement.getCurrency(),
        statement.getPeriodStart(),
        statement.getPeriodEnd(),
        statement.getOpeningBalance(),
        statement.getClosingBalance(),
        statement.getStatus(),
        statement.getCreatedAt(),
        statement.getClosedAt(),
        statement.getVersion(),
        totalIn,
        totalOut,
        matchedIn,
        matchedOut,
        totalIn.subtract(matchedIn),
        totalOut.subtract(matchedOut),
        difference,
        lines.stream()
            .sorted(Comparator.comparing(BankStatementLine::getLineNo))
            .map(
                line ->
                    new BankStatementView.Line(
                        line.getId(),
                        line.getLineNo(),
                        line.getTxnDate(),
                        line.getDirection(),
                        line.getAmount(),
                        line.getReference(),
                        line.getCounterparty(),
                        line.getStatus(),
                        line.getMatchedType(),
                        line.getMatchedId(),
                        line.getMatchedAt()))
            .toList());
  }

  private static BankLineDirection parseDirection(String value) {
    try {
      return BankLineDirection.valueOf(value.trim().toUpperCase());
    } catch (Exception ex) {
      throw new BizException(ErrorCode.BANK_STATEMENT_INVALID, "流水方向必须为 IN/OUT");
    }
  }

  private static BankLineMatchType parseMatchType(String value) {
    try {
      return BankLineMatchType.valueOf(value.trim().toUpperCase());
    } catch (Exception ex) {
      throw new BizException(ErrorCode.BANK_STATEMENT_LINE_INVALID, "匹配类型必须为 PAYMENT/RECEIPT");
    }
  }

  private static BankStatementStatus parseStatus(String value) {
    if (value == null || value.isBlank()) {
      return null;
    }
    try {
      return BankStatementStatus.valueOf(value.trim().toUpperCase());
    } catch (IllegalArgumentException ex) {
      throw new BizException(ErrorCode.BANK_STATEMENT_INVALID, "对账单状态不合法");
    }
  }

  private static String key(BigDecimal amount) {
    return amount.setScale(4, RoundingMode.HALF_UP).toPlainString();
  }

  private static BigDecimal money(BigDecimal value) {
    return value == null
        ? BigDecimal.ZERO
        : value.setScale(4, RoundingMode.HALF_UP);
  }

  private static String trimToNull(String value, int max) {
    if (value == null || value.isBlank()) {
      return null;
    }
    String trimmed = value.trim();
    return trimmed.length() > max ? trimmed.substring(0, max) : trimmed;
  }

  /** 导入行命令。 */
  public record LineCommand(
      LocalDate txnDate,
      String direction,
      BigDecimal amount,
      String reference,
      String counterparty) {}
}
