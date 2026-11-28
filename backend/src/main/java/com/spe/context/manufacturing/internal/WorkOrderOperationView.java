package com.spe.context.manufacturing.internal;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 工单工序投影（含工作中心）。 */
public record WorkOrderOperationView(
    long id,
    int opNo,
    String name,
    long workCenterId,
    String workCenterCode,
    String workCenterName,
    OperationStatus status,
    BigDecimal plannedQty,
    BigDecimal completedQty,
    BigDecimal scrapQty,
    BigDecimal setupMinutes,
    BigDecimal runMinutesPerUnit,
    LocalDateTime startedAt,
    LocalDateTime completedAt) {}
