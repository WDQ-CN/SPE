package com.spe.context.integration.internal;

import java.time.LocalDateTime;

/** 入站事件列表投影（不返回原始载荷）。 */
public record InboundWebhookEventView(
    long id,
    long sourceId,
    String source,
    String eventId,
    String eventType,
    String status,
    LocalDateTime receivedAt) {}
