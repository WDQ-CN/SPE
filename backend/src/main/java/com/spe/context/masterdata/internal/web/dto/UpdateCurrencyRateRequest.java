package com.spe.context.masterdata.internal.web.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;

/** 编辑汇率（币种/类型/公司为不可变键）。 */
public record UpdateCurrencyRateRequest(
    @NotNull(message = "汇率不能为空")
        @DecimalMin(value = "0", inclusive = false, message = "汇率必须大于 0")
        @Digits(integer = 9, fraction = 10, message = "汇率最多 9 位整数与 10 位小数")
        BigDecimal rate,
    @NotNull(message = "生效日期不能为空") LocalDate validFrom,
    @Size(max = 64, message = "汇率来源长度不得超过 64") String source,
    @NotNull(message = "版本不能为空") @Min(value = 0, message = "版本不能为负") Integer version) {}
