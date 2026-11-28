package com.spe.context.finance.internal;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** 费用报销视图（V1065）。 */
public record ExpenseClaimView(
    long id,
    String claimNo,
    long companyId,
    long plantId,
    long claimantId,
    String claimantName,
    ExpenseCategory category,
    BigDecimal amount,
    String currency,
    LocalDate expenseDate,
    String description,
    ExpenseClaimStatus status,
    LocalDateTime submittedAt,
    Long approvedBy,
    LocalDateTime approvedAt,
    String rejectReason,
    int version,
    LocalDateTime createdAt) {}
