package com.spe.context.manufacturing.internal.web.dto;

import jakarta.validation.constraints.DecimalMin;
import java.math.BigDecimal;

/** 工序报工。 */
public record ReportOperationRequest(
    @DecimalMin(value = "0.00", message = "合格数量不能为负") BigDecimal qtyGood,
    @DecimalMin(value = "0.00", message = "报废数量不能为负") BigDecimal qtyScrap,
    @DecimalMin(value = "0.00", message = "工时不能为负") BigDecimal minutes) {}
