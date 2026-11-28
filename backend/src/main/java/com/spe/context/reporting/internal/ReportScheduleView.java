package com.spe.context.reporting.internal;

import java.time.LocalDateTime;

/** 报表周期调度投影。 */
public record ReportScheduleView(
    long id,
    long companyId,
    long definitionId,
    String code,
    String reportName,
    String cronExpression,
    int asOfOffsetDays,
    boolean enabled,
    LocalDateTime lastRunAt,
    LocalDateTime nextRunAt,
    LocalDateTime createdAt) {}
