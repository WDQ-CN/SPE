package com.spe.context.finance.internal;

import java.math.BigDecimal;

/** 资产负债表行：科目余额（按正常余额方向取正）。 */
public record BalanceSheetLineView(
    long accountId, String accountCode, String accountName, BigDecimal amount) {}
