package com.spe.context.quality.internal;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** 质量成本列表投影。 */
public record QualityCostView(
    long id,
    String costNo,
    long companyId,
    QualityCostType costType,
    BigDecimal amount,
    String currency,
    LocalDate costDate,
    Long supplierId,
    Long itemId,
    String lotNo,
    String sourceType,
    Long sourceId,
    String description,
    LocalDateTime createdAt) {}
