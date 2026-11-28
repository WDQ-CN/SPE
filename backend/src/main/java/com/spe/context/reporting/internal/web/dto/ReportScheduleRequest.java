package com.spe.context.reporting.internal.web.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** 报表周期调度请求。 */
public record ReportScheduleRequest(
    @NotNull(message = "公司不能为空") Long companyId,
    @NotBlank(message = "报表编码不能为空") @Size(max = 64) String code,
    @NotBlank(message = "cron 不能为空") @Size(max = 64) String cronExpression,
    @Min(value = 0, message = "截止日偏移不能小于 0")
        @Max(value = 30, message = "截止日偏移不能超过 30")
        Integer offsetDays) {}
