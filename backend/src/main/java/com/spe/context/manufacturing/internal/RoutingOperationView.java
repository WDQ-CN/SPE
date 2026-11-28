package com.spe.context.manufacturing.internal;

import java.math.BigDecimal;

/** 工艺路线工序投影（含工作中心）。 */
public record RoutingOperationView(
    long id,
    int opNo,
    String name,
    long workCenterId,
    String workCenterCode,
    String workCenterName,
    BigDecimal setupMinutes,
    BigDecimal runMinutesPerUnit) {}
