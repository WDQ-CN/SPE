package com.spe.context.manufacturing.internal;

import java.math.BigDecimal;

/** 工单成本与标准成本差异。 */
public record WorkOrderCostView(
    long workOrderId,
    String orderNo,
    BigDecimal plannedQty,
    BigDecimal receivedQty,
    BigDecimal materialCost,
    BigDecimal laborCost,
    BigDecimal totalCost,
    BigDecimal actualUnitCost,
    BigDecimal standardUnitCost,
    BigDecimal variancePerUnit,
    BigDecimal varianceAmount,
    String status) {}
