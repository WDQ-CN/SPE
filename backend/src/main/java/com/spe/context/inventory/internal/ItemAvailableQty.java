package com.spe.context.inventory.internal;

import java.math.BigDecimal;

/** 公司+物料维度的可用量聚合投影。 */
public record ItemAvailableQty(long itemId, BigDecimal availableQty) {}
