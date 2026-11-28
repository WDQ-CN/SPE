package com.spe.context.reporting.internal.web.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** 报表口径登记（BI-008）：四要素齐全，负责人须为在职 ADMIN/MANAGER。 */
public record ReportCaliberRequest(
    @NotNull(message = "指标定义不能为空") @Size(max = 500, message = "指标定义不得超过 500")
        String caliber,
    @NotNull(message = "数据范围不能为空") @Size(max = 200, message = "数据范围不得超过 200")
        String dataScopeNote,
    @NotNull(message = "刷新频率不能为空") @Size(max = 200, message = "刷新频率不得超过 200")
        String refreshNote,
    @NotNull(message = "负责人不能为空") Long ownerId) {}
