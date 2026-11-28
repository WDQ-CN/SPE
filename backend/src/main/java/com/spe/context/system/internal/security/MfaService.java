package com.spe.context.system.internal.security;

import com.spe.common.web.BizException;
import com.spe.common.web.ErrorCode;
import com.spe.context.system.api.AuditAction;
import com.spe.context.system.api.AuditFacade;
import com.spe.context.system.api.UserStatus;
import com.spe.context.system.internal.user.SysUser;
import com.spe.context.system.internal.user.SysUserMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 本人 TOTP MFA 绑定/启用/停用（docs/erp/41、SEC-001）。 */
@Service
@RequiredArgsConstructor
public class MfaService {

  private final SysUserMapper userMapper;
  private final TotpService totpService;
  private final PasswordEncoder passwordEncoder;
  private final AuditFacade auditFacade;

  @Transactional(readOnly = true)
  public boolean status(String username) {
    return Boolean.TRUE.equals(requireEnabled(username).getMfaEnabled());
  }

  @Transactional
  public Setup setup(String username) {
    SysUser user = requireEnabled(username);
    if (Boolean.TRUE.equals(user.getMfaEnabled())) {
      throw new BizException(ErrorCode.MFA_NOT_READY, "MFA 已启用");
    }
    String secret = totpService.generateSecret();
    if (userMapper.setMfaSecret(user.getId(), secret) == 0) {
      throw new BizException(ErrorCode.MFA_NOT_READY);
    }
    auditFacade.recordForOperator(
        user.getId(), user.getUsername(), AuditAction.AUTH_MFA_SETUP, null, null, null);
    return new Setup(secret, totpService.otpauthUri(user.getUsername(), secret));
  }

  @Transactional
  public void enable(String username, String code) {
    SysUser user = requireEnabled(username);
    if (Boolean.TRUE.equals(user.getMfaEnabled())
        || user.getMfaSecret() == null
        || user.getMfaSecret().isBlank()) {
      throw new BizException(ErrorCode.MFA_NOT_READY, "请先初始化 MFA");
    }
    if (!totpService.verify(user.getMfaSecret(), code)) {
      throw new BizException(ErrorCode.MFA_CODE_INVALID);
    }
    if (userMapper.enableMfa(user.getId(), user.getMfaSecret()) == 0) {
      throw new BizException(ErrorCode.MFA_NOT_READY);
    }
    auditFacade.recordForOperator(
        user.getId(), user.getUsername(), AuditAction.AUTH_MFA_ENABLE, null, null, null);
  }

  @Transactional
  public void disable(String username, String password, String code) {
    SysUser user = requireEnabled(username);
    if (!passwordEncoder.matches(password, user.getPasswordHash())) {
      throw new BizException(ErrorCode.PASSWORD_MISMATCH);
    }
    if (!Boolean.TRUE.equals(user.getMfaEnabled())
        || user.getMfaSecret() == null
        || !totpService.verify(user.getMfaSecret(), code)) {
      throw new BizException(ErrorCode.MFA_CODE_INVALID);
    }
    if (userMapper.disableMfa(user.getId()) == 0) {
      throw new BizException(ErrorCode.MFA_NOT_READY);
    }
    auditFacade.recordForOperator(
        user.getId(), user.getUsername(), AuditAction.AUTH_MFA_DISABLE, null, null, null);
  }

  private SysUser requireEnabled(String username) {
    return userMapper
        .findByUsernameForAuth(username)
        .filter(user -> user.getStatus() == UserStatus.ENABLED)
        .orElseThrow(() -> new BizException(ErrorCode.UNAUTHORIZED));
  }

  public record Setup(String secret, String otpauthUri) {}
}
