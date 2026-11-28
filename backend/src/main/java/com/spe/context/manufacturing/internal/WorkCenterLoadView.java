package com.spe.context.manufacturing.internal;

import java.math.BigDecimal;

/** 工作中心负荷视图（MFG-009）：剩余工时 / 日产能 = 负荷天数。 */
public record WorkCenterLoadView(
    long workCenterId,
    String code,
    String name,
    BigDecimal capacityPerDay,
    long openOperations,
    BigDecimal remainingMinutes,
    BigDecimal loadDays,
    boolean overloaded) {}
