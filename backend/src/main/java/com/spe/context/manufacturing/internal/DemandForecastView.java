package com.spe.context.manufacturing.internal;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 需求预测投影。 */
public record DemandForecastView(
    long id,
    long companyId,
    long itemId,
    String itemCode,
    String itemName,
    String period,
    BigDecimal qty,
    int version,
    LocalDateTime updatedAt) {}
