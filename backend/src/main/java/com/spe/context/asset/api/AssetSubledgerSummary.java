package com.spe.context.asset.api;

import java.math.BigDecimal;

/** 固定资产子账汇总（PAH-005 的对账输入）：仅 ACTIVE 资产，处置后从净值中移除。 */
public record AssetSubledgerSummary(
    BigDecimal originalCost, BigDecimal accumulatedDepreciation, BigDecimal netBookValue) {}
