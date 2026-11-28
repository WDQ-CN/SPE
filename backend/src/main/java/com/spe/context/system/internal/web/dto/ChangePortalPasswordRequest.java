package com.spe.context.system.internal.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 门户修改口令。 */
public record ChangePortalPasswordRequest(
    @NotBlank(message = "当前口令不能为空") String currentPassword,
    @NotBlank(message = "新口令不能为空") @Size(max = 128, message = "新口令长度不得超过 128")
        String newPassword) {}
