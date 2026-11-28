package com.spe.context.manufacturing.internal;

import java.time.LocalDateTime;
import java.util.List;

/** 工艺路线详情投影。 */
public record RoutingView(
    long id,
    String routingNo,
    long companyId,
    long itemId,
    String itemCode,
    String itemName,
    String version,
    RoutingStatus status,
    LocalDateTime createdAt,
    LocalDateTime activatedAt,
    List<RoutingOperationView> operations) {}
