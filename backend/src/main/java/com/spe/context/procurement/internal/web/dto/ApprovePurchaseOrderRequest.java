package com.spe.context.procurement.internal.web.dto;

import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

/** PO 审批请求：可选超预算放行与原因（V1063 预算控制）。 */
public record ApprovePurchaseOrderRequest(
    @PositiveOrZero(message = "版本号不能为负") int version,
    Boolean budgetOverride,
    @Size(max = 255, message = "超预算放行原因不得超过 255 字") String budgetOverrideReason) {}
