package com.spe.context.quality.internal.web.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;

/** 质量成本请求。 */
public record QualityCostRequests() {

  public record Create(
      @NotNull(message = "公司不能为空") Long companyId,
      @NotBlank(message = "成本分类不能为空")
          @Pattern(
              regexp = "PREVENTION|APPRAISAL|INTERNAL_FAILURE|EXTERNAL_FAILURE",
              message = "成本分类必须为 PREVENTION/APPRAISAL/INTERNAL_FAILURE/EXTERNAL_FAILURE")
          String costType,
      @NotNull(message = "金额不能为空")
          @DecimalMin(value = "0.0001", message = "金额必须大于 0")
          @Digits(integer = 15, fraction = 4, message = "金额最多 15 位整数与 4 位小数")
          BigDecimal amount,
      @Size(min = 3, max = 3, message = "币种必须为 3 位")
          @Pattern(regexp = "[A-Za-z]{3}", message = "币种必须为 3 位字母")
          String currency,
      LocalDate costDate,
      Long supplierId,
      Long itemId,
      @Size(max = 64, message = "批次长度不得超过 64") String lotNo,
      @Size(max = 32, message = "来源类型长度不得超过 32") String sourceType,
      Long sourceId,
      @Size(max = 500, message = "说明长度不得超过 500") String description) {}
}
