package com.spe.context.sales.internal.web.dto;

import jakarta.validation.constraints.Size;

/** 销售订单确认；ATP 或最低毛利不足时必须显式放行并填写原因。 */
public record ConfirmSalesOrderRequest(
    Boolean overrideAtp,
    Boolean overridePrice,
    @Size(max = 200, message = "放行原因长度不得超过 200") String overrideReason) {}
