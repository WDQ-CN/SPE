package com.spe.context.asset.internal;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** 资产维修列表/详情投影。 */
public record AssetMaintenanceView(
    long id,
    String orderNo,
    long companyId,
    long assetId,
    String assetNo,
    String assetName,
    AssetMaintenanceType maintenanceType,
    String description,
    LocalDate plannedDate,
    AssetMaintenanceStatus status,
    BigDecimal cost,
    BigDecimal partsCost,
    BigDecimal otherCost,
    String currency,
    LocalDateTime startedAt,
    LocalDateTime completedAt,
    LocalDateTime createdAt) {}
