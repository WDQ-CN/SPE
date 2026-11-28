package com.spe.context.system.internal.web.dto;

import com.spe.context.system.api.DataScopeType;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/** 用户数据范围授权请求（docs/erp/41 SEC-003）。 */
public record UpdateDataScopeRequest(
    @NotNull(message = "数据范围类型不能为空") DataScopeType type,
    @Positive(message = "公司 id 必须为正") Long companyId,
    @Positive(message = "工厂 id 必须为正") Long plantId,
    @Positive(message = "仓库 id 必须为正") Long warehouseId,
    @NotNull(message = "版本不能为空") @Min(0) Integer version) {}
