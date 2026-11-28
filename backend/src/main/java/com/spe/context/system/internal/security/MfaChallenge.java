package com.spe.context.system.internal.security;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Data;

/** MFA 登录挑战（V1052）。 */
@Data
@TableName("auth_mfa_challenge")
public class MfaChallenge {

  @TableId(type = IdType.AUTO)
  private Long id;

  private Long userId;
  private String tokenHash;
  private LocalDateTime expiresAt;
  private Boolean consumed;
  private Integer attempts;
  private LocalDateTime createdAt;
}
