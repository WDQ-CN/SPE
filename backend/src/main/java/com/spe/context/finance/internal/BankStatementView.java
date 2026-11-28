package com.spe.context.finance.internal;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** 银行对账单详情与对账汇总（V1068）。 */
public record BankStatementView(
    long id,
    String statementNo,
    long companyId,
    String accountName,
    String currency,
    LocalDate periodStart,
    LocalDate periodEnd,
    BigDecimal openingBalance,
    BigDecimal closingBalance,
    BankStatementStatus status,
    LocalDateTime createdAt,
    LocalDateTime closedAt,
    int version,
    BigDecimal totalIn,
    BigDecimal totalOut,
    BigDecimal matchedIn,
    BigDecimal matchedOut,
    BigDecimal unmatchedIn,
    BigDecimal unmatchedOut,
    BigDecimal balanceDifference,
    List<Line> lines) {

  public record Line(
      long id,
      int lineNo,
      LocalDate txnDate,
      BankLineDirection direction,
      BigDecimal amount,
      String reference,
      String counterparty,
      BankLineStatus status,
      BankLineMatchType matchedType,
      Long matchedId,
      LocalDateTime matchedAt) {}
}
