package com.spe.context.quality.internal;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 质量召回投影。 */
public record QualityRecallView(
    long id,
    String recallNo,
    long companyId,
    long itemId,
    String itemCode,
    String itemName,
    String lotNo,
    Long supplierId,
    String reason,
    BigDecimal heldQty,
    QualityRecallStatus status,
    String disposition,
    LocalDateTime createdAt,
    LocalDateTime closedAt) {}
