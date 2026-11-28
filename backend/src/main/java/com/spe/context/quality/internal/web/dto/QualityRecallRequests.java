package com.spe.context.quality.internal.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** 质量召回请求。 */
public record QualityRecallRequests() {

  public record Create(
      @NotNull(message = "公司不能为空") Long companyId,
      @NotNull(message = "物料不能为空") Long itemId,
      @NotBlank(message = "批次不能为空") @Size(max = 64) String lotNo,
      Long supplierId,
      @NotBlank(message = "召回原因不能为空") @Size(max = 500) String reason) {}

  public record Close(@NotBlank(message = "处置结论不能为空") @Size(max = 500) String disposition) {}

  public record Cancel(@Size(max = 500) String reason) {}
}
