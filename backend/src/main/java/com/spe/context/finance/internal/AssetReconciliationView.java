package com.spe.context.finance.internal;

import java.math.BigDecimal;

/** 固定资产子账与 GL 原值/累计折旧对账报告（PAH-005）。 */
public record AssetReconciliationView(
    long companyId,
    BigDecimal originalCost,
    BigDecimal accumulatedDepreciation,
    BigDecimal netBookValue,
    BigDecimal glOriginalCost,
    BigDecimal glAccumulatedDepreciation,
    BigDecimal glNetBookValue,
    BigDecimal difference,
    boolean reconciled) {}
