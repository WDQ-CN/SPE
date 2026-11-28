package com.spe.context.manufacturing.internal;

import java.math.BigDecimal;

/** 已下达/生产中工单的未领组件需求（按物料聚合）。 */
public record OpenWorkOrderDemandRow(long itemId, BigDecimal qty) {}
