package com.spe.context.workflow.internal;

import java.time.LocalDateTime;

/** 委托投影：带上双方姓名，治理页不必再逐条解析用户。 */
public record WorkflowDelegationView(
    long id,
    Long companyId,
    long fromUserId,
    String fromUserName,
    long toUserId,
    String toUserName,
    LocalDateTime startAt,
    LocalDateTime endAt,
    String reason,
    String status,
    LocalDateTime createdAt,
    LocalDateTime revokedAt) {}
