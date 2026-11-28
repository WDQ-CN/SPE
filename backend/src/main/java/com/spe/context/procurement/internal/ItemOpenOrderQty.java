package com.spe.context.procurement.internal;

import java.math.BigDecimal;

/** 公司+物料维度的采购在途聚合投影。 */
public record ItemOpenOrderQty(long itemId, BigDecimal openQty) {}
