package com.spe.context.manufacturing.internal;

import java.math.BigDecimal;

/** 计划订单投影（含物料编码/名称）。 */
public record PlannedOrderView(
    long id,
    long runId,
    long itemId,
    String itemCode,
    String itemName,
    PlannedOrderType orderType,
    BigDecimal qty,
    String uom,
    int levelNo,
    BigDecimal grossQty,
    BigDecimal onHandQty,
    BigDecimal scheduledQty,
    PlannedOrderStatus status,
    Long workOrderId) {}
