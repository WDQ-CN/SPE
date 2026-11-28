package com.spe.context.manufacturing.internal;

import java.math.BigDecimal;

/** 工作中心未完工负荷聚合。 */
public record WorkCenterLoadRow(
    long workCenterId, long openOperations, BigDecimal remainingMinutes) {}
