package com.spe.context.integration.internal;

/** 入站接收回执。 */
public record InboundWebhookReceipt(
    long eventId, String source, String externalEventId, String status, boolean duplicate) {}
