package com.spe.context.sales.internal;

import java.math.BigDecimal;

/** 销售开放需求的聚合查询投影。 */
public record SalesOpenDemandRow(long itemId, BigDecimal remainingQty) {}
