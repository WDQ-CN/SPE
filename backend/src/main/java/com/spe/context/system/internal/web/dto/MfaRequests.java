package com.spe.context.system.internal.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

/** MFA 请求。 */
public record MfaRequests() {

  public record Code(@NotBlank @Pattern(regexp = "\\d{6}", message = "验证码必须为 6 位数字") String code) {}

  public record Disable(
      @NotBlank(message = "口令不能为空") String password,
      @NotBlank @Pattern(regexp = "\\d{6}", message = "验证码必须为 6 位数字") String code) {}

  public record Verify(
      @NotBlank(message = "挑战 Token 不能为空") String challengeToken,
      @NotBlank @Pattern(regexp = "\\d{6}", message = "验证码必须为 6 位数字") String code) {}
}
