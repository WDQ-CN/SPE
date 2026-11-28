package com.spe.context.finance.internal;

import java.math.BigDecimal;

/** 利润表行：科目当期发生额（按正常余额方向取正）。 */
public record IncomeStatementLineView(
    long accountId, String accountCode, String accountName, BigDecimal amount) {}
