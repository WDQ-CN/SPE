package com.spe.context.integration.internal;

import java.time.LocalDateTime;

/** 入站来源视图（不包含密钥）。 */
public record InboundWebhookSourceView(
    long id,
    long companyId,
    String source,
    InboundWebhookSourceStatus status,
    Long createdBy,
    LocalDateTime createdAt,
    int version) {}
