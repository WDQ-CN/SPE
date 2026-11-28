package com.spe.context.sales.api;

import java.math.BigDecimal;

/** 未发货的销售需求行（按物料聚合）。 */
public record SalesDemandLine(long itemId, BigDecimal qty) {}
