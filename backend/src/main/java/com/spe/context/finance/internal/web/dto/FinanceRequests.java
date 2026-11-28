package com.spe.context.finance.internal.web.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** 财务写请求。 */
public final class FinanceRequests {

  private FinanceRequests() {}

  public record CreateManualJournal(
      @NotNull(message = "公司不能为空") Long companyId,
      @NotNull(message = "记账日期不能为空") LocalDate entryDate,
      @Pattern(regexp = "[A-Za-z]{3}", message = "币种必须为 3 位字母") String currency,
      @Size(max = 200, message = "摘要长度不得超过 200") String description,
      @Size(max = 200, message = "原因长度不得超过 200") String reason,
      @NotEmpty(message = "手工凭证至少需要两行") @Valid List<ManualJournalLine> lines) {}

  public record ManualJournalLine(
      @NotNull(message = "科目不能为空") Long accountId,
      @DecimalMin(value = "0.00", message = "借方金额不能为负") BigDecimal debit,
      @DecimalMin(value = "0.00", message = "贷方金额不能为负") BigDecimal credit,
      @Size(max = 200, message = "行摘要长度不得超过 200") String description) {}

  public record ReverseJournalEntry(
      @NotBlank(message = "红冲原因不能为空") @Size(max = 200, message = "原因长度不得超过 200")
          String reason) {}

  public record ReopenPeriod(
      @NotBlank(message = "重开原因不能为空") @Size(max = 200, message = "原因长度不得超过 200")
          String reason) {}

  public record CreateBudget(
      @NotNull(message = "公司不能为空") Long companyId,
      Long plantId,
      @NotNull(message = "预算年度不能为空")
          @Min(value = 2000, message = "预算年度必须在 2000~2100")
          @Max(value = 2100, message = "预算年度必须在 2000~2100")
          Integer fiscalYear,
      @NotNull(message = "预算月份不能为空")
          @Min(value = 1, message = "预算月份必须在 1~12")
          @Max(value = 12, message = "预算月份必须在 1~12")
          Integer fiscalMonth,
      @NotNull(message = "预算金额不能为空")
          @DecimalMin(value = "0.00", message = "预算金额不能为负")
          BigDecimal amount) {}

  public record UpdateBudget(
      @NotNull(message = "预算金额不能为空")
          @DecimalMin(value = "0.00", message = "预算金额不能为负")
          BigDecimal amount,
      @PositiveOrZero(message = "版本号不能为负") int version) {}

  public record CloseBudget(@PositiveOrZero(message = "版本号不能为负") int version) {}

  public record CreateExpenseClaim(
      @NotNull(message = "公司不能为空") Long companyId,
      Long plantId,
      @NotBlank(message = "费用类别不能为空") @Size(max = 32) String category,
      @NotNull(message = "金额不能为空")
          @DecimalMin(value = "0.01", message = "金额必须大于 0")
          BigDecimal amount,
      @Pattern(regexp = "[A-Za-z]{3}", message = "币种必须为 3 位字母") String currency,
      @NotNull(message = "费用发生日不能为空") LocalDate expenseDate,
      @Size(max = 255, message = "说明长度不得超过 255") String description) {}

  public record VersionedExpenseClaim(
      @PositiveOrZero(message = "版本号不能为负") int version) {}

  public record RejectExpenseClaim(
      @NotBlank(message = "驳回原因不能为空") @Size(max = 255, message = "驳回原因不得超过 255")
          String reason,
      @PositiveOrZero(message = "版本号不能为负") int version) {}

  public record CreateBankStatement(
      @NotNull(message = "公司不能为空") Long companyId,
      @NotBlank(message = "账户名称不能为空") @Size(max = 128) String accountName,
      @Pattern(regexp = "[A-Za-z]{3}", message = "币种必须为 3 位字母") String currency,
      @NotNull(message = "期间开始不能为空") LocalDate periodStart,
      @NotNull(message = "期间结束不能为空") LocalDate periodEnd,
      BigDecimal openingBalance,
      BigDecimal closingBalance,
      @NotEmpty(message = "至少需要一行流水") @Valid List<BankLine> lines) {}

  public record BankLine(
      @NotNull(message = "交易日期不能为空") LocalDate txnDate,
      @NotBlank(message = "方向不能为空") @Size(max = 4) String direction,
      @NotNull(message = "金额不能为空")
          @DecimalMin(value = "0.01", message = "金额必须大于 0")
          BigDecimal amount,
      @Size(max = 128) String reference,
      @Size(max = 128) String counterparty) {}

  public record MatchBankLine(
      @NotBlank(message = "匹配类型不能为空") @Size(max = 16) String targetType,
      @NotNull(message = "业务单据不能为空") Long targetId) {}

  public record VersionedBankStatement(
      @PositiveOrZero(message = "版本号不能为负") int version) {}
}
