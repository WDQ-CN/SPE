package com.spe.context.masterdata.internal.web.dto;

import com.spe.context.masterdata.api.CurrencyRateType;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;

/** 新增汇率。 */
public record CreateCurrencyRateRequest(
    @NotNull(message = "公司不能为空") @Positive(message = "公司参数不合法") Long companyId,
    @NotBlank(message = "币种不能为空")
        @Pattern(regexp = "[A-Za-z]{3}", message = "币种必须为 3 位字母")
        String currency,
    @NotNull(message = "汇率类型不能为空") CurrencyRateType rateType,
    @NotNull(message = "汇率不能为空")
        @DecimalMin(value = "0", inclusive = false, message = "汇率必须大于 0")
        @Digits(integer = 9, fraction = 10, message = "汇率最多 9 位整数与 10 位小数")
        BigDecimal rate,
    @NotNull(message = "生效日期不能为空") LocalDate validFrom,
    @Size(max = 64, message = "汇率来源长度不得超过 64") String source) {}
