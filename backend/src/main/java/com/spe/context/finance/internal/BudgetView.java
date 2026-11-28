package com.spe.context.finance.internal;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 预算视图：可用额 = 预算 - 占用 - 已发生。 */
public record BudgetView(
    long id,
    long companyId,
    long plantId,
    int fiscalYear,
    int fiscalMonth,
    BigDecimal budgetAmount,
    BigDecimal committedAmount,
    BigDecimal actualAmount,
    BigDecimal availableAmount,
    String status,
    int version,
    LocalDateTime createdAt) {}
