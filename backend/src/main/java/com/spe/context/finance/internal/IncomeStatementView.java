package com.spe.context.finance.internal;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * 利润表（docs/erp/34 FIN-014）。
 *
 * <p>收入按贷方净额、费用按借方净额；净利润 = 收入合计 - 费用合计。
 * from/to 为空表示不限期间。
 */
public record IncomeStatementView(
    long companyId,
    LocalDate from,
    LocalDate to,
    List<IncomeStatementLineView> revenue,
    List<IncomeStatementLineView> expenses,
    BigDecimal totalRevenue,
    BigDecimal totalExpense,
    BigDecimal netProfit) {}
