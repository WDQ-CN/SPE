package com.spe.context.integration.internal.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** 入站 Webhook 管理请求。 */
public final class InboundWebhookRequests {

  private InboundWebhookRequests() {}

  public record CreateSource(
      @NotNull(message = "公司不能为空") Long companyId,
      @NotBlank(message = "来源标识不能为空")
          @Pattern(regexp = "[a-zA-Z0-9-]{2,32}", message = "来源标识只能包含字母/数字/-")
          String source,
      @NotBlank(message = "密钥不能为空") @Size(min = 16, max = 128, message = "密钥长度 16~128")
          String secret) {}

  public record ChangeStatus(
      @NotBlank(message = "状态不能为空")
          @Pattern(regexp = "ACTIVE|DISABLED", message = "状态必须为 ACTIVE/DISABLED")
          String status,
      @NotNull(message = "版本不能为空") Integer version) {}
}
