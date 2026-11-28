package com.spe.context.manufacturing.internal.web.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.math.BigDecimal;

/** 需求预测写入。 */
public record UpsertDemandForecastRequest(
    @NotNull(message = "公司不能为空") Long companyId,
    @NotNull(message = "物料不能为空") Long itemId,
    @NotBlank(message = "期间不能为空")
        @Pattern(regexp = "\\d{4}-(0[1-9]|1[0-2])", message = "期间格式必须为 YYYY-MM")
        String period,
    @NotNull(message = "预测数量不能为空")
        @DecimalMin(value = "0", message = "预测数量不能为负")
        @Digits(integer = 15, fraction = 6, message = "预测数量最多 15 位整数与 6 位小数")
        BigDecimal qty) {}
