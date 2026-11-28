package com.spe.context.manufacturing.internal;

import java.time.LocalDateTime;
import java.util.List;

/** MRP 运行详情投影。 */
public record MrpRunView(
    long id,
    String runNo,
    long companyId,
    long plantId,
    MrpRunStatus status,
    int demandItemCount,
    int plannedOrderCount,
    String errorMessage,
    LocalDateTime createdAt,
    LocalDateTime completedAt,
    List<PlannedOrderView> plannedOrders) {}
