package com.spe.context.quality.internal;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 召回客户通知投影。 */
public record QualityRecallNoticeView(
    long id,
    long recallId,
    long customerId,
    String customerCode,
    String customerName,
    String channel,
    String status,
    int shipmentCount,
    BigDecimal shippedQty,
    String message,
    LocalDateTime createdAt,
    LocalDateTime sentAt,
    LocalDateTime acknowledgedAt) {}
