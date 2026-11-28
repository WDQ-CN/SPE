package com.spe.context.finance.internal;

import com.spe.common.web.BizException;
import com.spe.common.web.ErrorCode;
import com.spe.context.masterdata.api.CompanyBrief;
import com.spe.context.masterdata.api.MasterDataQueryFacade;
import com.spe.context.system.api.AuditAction;
import com.spe.context.system.api.AuditFacade;
import com.spe.context.system.api.AuditTargetType;
import com.spe.context.system.api.DataScopeFacade;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 手工凭证与红冲（docs/erp/34：凭证不可改删，更正走反向凭证并关联原凭证）。 */
@Service
@RequiredArgsConstructor
public class ManualJournalService {

  private static final int MAX_DESCRIPTION_LENGTH = 200;

  private final ManualJournalMapper manualJournalMapper;
  private final JournalEntryMapper entryMapper;
  private final JournalLineMapper lineMapper;
  private final JournalPostingService postingService;
  private final MasterDataQueryFacade masterDataQueryFacade;
  private final FinancePresenter presenter;
  private final AuditFacade auditFacade;
  private final DataScopeFacade dataScopeFacade;

  @Transactional
  public JournalEntryView post(
      long operatorId,
      long companyId,
      LocalDate entryDate,
      String currency,
      String description,
      String reason,
      List<ManualJournalLineCommand> commands) {
    ensureCompany(companyId, operatorId);
    CompanyBrief company =
        masterDataQueryFacade
            .findCompany(companyId)
            .filter(CompanyBrief::active)
            .orElseThrow(() -> new BizException(ErrorCode.COMPANY_NOT_FOUND));
    if (entryDate == null) {
      throw new BizException(ErrorCode.MANUAL_JOURNAL_INVALID, "记账日期不能为空");
    }
    if (commands == null || commands.size() < 2) {
      throw new BizException(ErrorCode.MANUAL_JOURNAL_INVALID, "手工凭证至少需要两行");
    }
    String normalizedDescription = normalizeText(description, "手工凭证");
    List<JournalPostingService.ManualPostLine> lines = new ArrayList<>();
    BigDecimal debitTotal = BigDecimal.ZERO;
    BigDecimal creditTotal = BigDecimal.ZERO;
    for (ManualJournalLineCommand command : commands) {
      BigDecimal debit = FinanceSupport.money(command.debit());
      BigDecimal credit = FinanceSupport.money(command.credit());
      if (debit.signum() < 0 || credit.signum() < 0) {
        throw new BizException(ErrorCode.MANUAL_JOURNAL_INVALID, "借贷金额不能为负");
      }
      if (debit.signum() > 0 && credit.signum() > 0) {
        throw new BizException(ErrorCode.MANUAL_JOURNAL_INVALID, "同一行借贷只能填一边");
      }
      if (debit.signum() == 0 && credit.signum() == 0) {
        throw new BizException(ErrorCode.MANUAL_JOURNAL_INVALID, "分录行金额不能为 0");
      }
      debitTotal = debitTotal.add(debit);
      creditTotal = creditTotal.add(credit);
      lines.add(
          new JournalPostingService.ManualPostLine(
              command.accountId(),
              debit,
              credit,
              normalizeText(command.description(), normalizedDescription)));
    }
    if (debitTotal.compareTo(creditTotal) != 0 || debitTotal.signum() <= 0) {
      throw new BizException(
          ErrorCode.JOURNAL_ENTRY_UNBALANCED,
          "借方 " + debitTotal + " / 贷方 " + creditTotal);
    }
    String normalizedCurrency = normalizeCurrency(currency, company);
    ManualJournal manual = new ManualJournal();
    manual.setCompanyId(companyId);
    manual.setEntryType(ManualJournalType.MANUAL);
    manual.setEntryDate(entryDate);
    manual.setCurrency(normalizedCurrency);
    manual.setDescription(normalizedDescription);
    manual.setReason(trimToNull(reason));
    manual.setCreatedBy(operatorId);
    manualJournalMapper.insert(manual);
    JournalEntry entry =
        postingService.postManual(
            operatorId,
            manual.getId(),
            companyId,
            entryDate,
            normalizedCurrency,
            debitTotal,
            normalizedDescription,
            lines,
            false);
    if (entry == null) {
      throw new BizException(ErrorCode.MANUAL_JOURNAL_INVALID, "凭证未生成");
    }
    Map<String, Object> detail = new java.util.LinkedHashMap<>();
    detail.put("entryId", entry.getId());
    detail.put("docNo", entry.getDocNo());
    detail.put("total", debitTotal);
    if (manual.getReason() != null) {
      detail.put("reason", manual.getReason());
    }
    auditFacade.record(
        AuditAction.MANUAL_JOURNAL_POST,
        AuditTargetType.MANUAL_JOURNAL,
        manual.getId(),
        detail);
    return presenter.entry(entry);
  }

  @Transactional
  public JournalEntryView reverse(long operatorId, long entryId, String reason) {
    String normalizedReason = reason == null ? null : reason.trim();
    if (normalizedReason == null || normalizedReason.isEmpty()) {
      throw new BizException(ErrorCode.MANUAL_JOURNAL_INVALID, "红冲必须填写原因");
    }
    JournalEntry original =
        entryMapper
            .lockById(entryId)
            .orElseThrow(() -> new BizException(ErrorCode.JOURNAL_ENTRY_NOT_FOUND));
    ensureCompany(original.getCompanyId(), operatorId);
    if (!JournalPostingService.SOURCE_MANUAL.equals(original.getSourceType())) {
      // 系统来源凭证只允许由业务单据冲销，手工红冲会让 GL 与子账脱钩且无法重复过账。
      throw new BizException(
          ErrorCode.JOURNAL_ENTRY_REVERSAL_INVALID, "系统生成凭证不能手工红冲，请从来源单据冲销");
    }
    if (!"POSTED".equals(original.getStatus()) || original.getReversedById() != null) {
      throw new BizException(ErrorCode.JOURNAL_ENTRY_REVERSAL_INVALID);
    }
    if (manualJournalMapper.findByReversalOfEntry(entryId).isPresent()) {
      throw new BizException(ErrorCode.JOURNAL_ENTRY_REVERSAL_INVALID, "凭证已红冲");
    }
    List<JournalLine> originalLines = lineMapper.findByEntryId(entryId);
    if (originalLines.isEmpty()) {
      throw new BizException(ErrorCode.JOURNAL_ENTRY_REVERSAL_INVALID, "原凭证没有分录行");
    }
    LocalDate reversalDate = LocalDate.now(ZoneOffset.UTC);
    ManualJournal reversal = new ManualJournal();
    reversal.setCompanyId(original.getCompanyId());
    reversal.setEntryType(ManualJournalType.REVERSAL);
    reversal.setEntryDate(reversalDate);
    reversal.setCurrency(original.getCurrency());
    reversal.setDescription("红冲 " + original.getDocNo());
    reversal.setReversalOfEntryId(entryId);
    reversal.setReason(normalizedReason);
    reversal.setCreatedBy(operatorId);
    try {
      manualJournalMapper.insert(reversal);
    } catch (DuplicateKeyException ex) {
      throw new BizException(ErrorCode.JOURNAL_ENTRY_REVERSAL_INVALID, "凭证已红冲");
    }
    List<JournalPostingService.ManualPostLine> reversedLines =
        originalLines.stream()
            .map(
                line ->
                    new JournalPostingService.ManualPostLine(
                        line.getAccountId(),
                        line.getCredit(),
                        line.getDebit(),
                        "红冲：" + normalizeText(line.getDescription(), original.getDocNo())))
            .toList();
    JournalEntry reversalEntry =
        postingService.postManual(
            operatorId,
            reversal.getId(),
            original.getCompanyId(),
            reversalDate,
            original.getCurrency(),
            original.getTotalAmount(),
            reversal.getDescription(),
            reversedLines,
            true);
    if (reversalEntry == null
        || entryMapper.markReversed(entryId, reversalEntry.getId()) == 0) {
      throw new BizException(ErrorCode.JOURNAL_ENTRY_REVERSAL_INVALID);
    }
    auditFacade.record(
        AuditAction.MANUAL_JOURNAL_REVERSE,
        AuditTargetType.JOURNAL_ENTRY,
        entryId,
        Map.of(
            "reversalEntryId", reversalEntry.getId(),
            "reversalDocNo", reversalEntry.getDocNo(),
            "reason", normalizedReason));
    return presenter.entry(reversalEntry);
  }

  private void ensureCompany(long companyId, long operatorId) {
    if (!dataScopeFacade.scopeOf(operatorId).allowsCompany(companyId)) {
      throw new BizException(ErrorCode.DATA_SCOPE_DENIED);
    }
  }

  private static String normalizeCurrency(String currency, CompanyBrief company) {
    String value =
        currency == null || currency.isBlank()
            ? company.baseCurrency()
            : currency.trim().toUpperCase(Locale.ROOT);
    if (value == null || !value.matches("[A-Z]{3}")) {
      throw new BizException(ErrorCode.MANUAL_JOURNAL_INVALID, "币种必须为 3 位字母");
    }
    if (!value.equals(company.baseCurrency())) {
      throw new BizException(
          ErrorCode.MANUAL_JOURNAL_INVALID,
          "手工凭证仅支持公司本位币 " + company.baseCurrency());
    }
    return value;
  }

  private static String normalizeText(String value, String fallback) {
    String trimmed = value == null ? null : value.trim();
    if (trimmed == null || trimmed.isEmpty()) {
      return fallback;
    }
    if (trimmed.length() > MAX_DESCRIPTION_LENGTH) {
      throw new BizException(
          ErrorCode.MANUAL_JOURNAL_INVALID, "摘要长度不得超过 " + MAX_DESCRIPTION_LENGTH);
    }
    return trimmed;
  }

  private static String trimToNull(String value) {
    String trimmed = value == null ? null : value.trim();
    return trimmed == null || trimmed.isEmpty() ? null : trimmed;
  }
}
