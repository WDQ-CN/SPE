package com.spe.context.manufacturing.internal.web.dto;

import jakarta.validation.constraints.NotNull;

/** 运行 MRP。 */
public record CreateMrpRunRequest(
    @NotNull(message = "公司不能为空") Long companyId,
    @NotNull(message = "工厂不能为空") Long plantId) {}
