package com.spe.context.system.internal.portal;

import com.spe.context.system.api.AuditAction;
import com.spe.context.system.api.AuditFacade;
import com.spe.context.system.api.AuditTargetType;
import com.spe.context.system.internal.security.PasswordPolicy;
import com.spe.common.web.BizException;
import com.spe.common.web.ErrorCode;
import java.util.LinkedHashMap;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 门户账号管理（内部管理员创建）与请求期状态校验。 */
@Service
@RequiredArgsConstructor
public class SupplierPortalUserService {

  private final SupplierPortalUserMapper userMapper;
  private final SupplierPortalRefreshTokenMapper refreshTokenMapper;
  private final PasswordEncoder passwordEncoder;
  private final AuditFacade auditFacade;

  @Transactional
  public SupplierPortalUserView create(long supplierId, String loginName, String rawPassword) {
    String normalizedLogin = loginName == null ? null : loginName.trim();
    if (normalizedLogin == null || normalizedLogin.isEmpty()) {
      throw new BizException(ErrorCode.BAD_REQUEST, "门户登录名不能为空");
    }
    PasswordPolicy.validateOrThrow(rawPassword);
    SupplierPortalUser user = new SupplierPortalUser();
    user.setSupplierId(supplierId);
    user.setLoginName(normalizedLogin);
    user.setPasswordHash(passwordEncoder.encode(rawPassword));
    user.setStatus(SupplierPortalUserStatus.ACTIVE);
    user.setFailedAttempts(0);
    user.setVersion(0);
    try {
      userMapper.insert(user);
    } catch (DuplicateKeyException ex) {
      throw new BizException(ErrorCode.SUPPLIER_PORTAL_LOGIN_EXISTS);
    }
    Map<String, Object> detail = new LinkedHashMap<>();
    detail.put("supplierId", supplierId);
    detail.put("loginName", normalizedLogin);
    auditFacade.record(
        AuditAction.SUPPLIER_PORTAL_USER_CREATE,
        AuditTargetType.SUPPLIER_PORTAL_USER,
        user.getId(),
        detail);
    return new SupplierPortalUserView(
        user.getId(), supplierId, null, null, normalizedLogin, user.getStatus());
  }

  @Transactional
  public void changePassword(long portalUserId, String currentPassword, String newPassword) {
    SupplierPortalUser user =
        userMapper
            .findById(portalUserId)
            .orElseThrow(() -> new BizException(ErrorCode.SUPPLIER_PORTAL_USER_NOT_FOUND));
    if (user.getStatus() != SupplierPortalUserStatus.ACTIVE) {
      throw new BizException(ErrorCode.SUPPLIER_PORTAL_USER_STATUS_INVALID);
    }
    if (!passwordEncoder.matches(currentPassword, user.getPasswordHash())) {
      throw new BizException(ErrorCode.SUPPLIER_PORTAL_PASSWORD_INVALID, "当前口令不正确");
    }
    PasswordPolicy.validateOrThrow(newPassword);
    if (passwordEncoder.matches(newPassword, user.getPasswordHash())) {
      throw new BizException(ErrorCode.SUPPLIER_PORTAL_PASSWORD_INVALID, "新口令不能与当前口令相同");
    }
    if (userMapper.updatePasswordHash(portalUserId, passwordEncoder.encode(newPassword)) == 0) {
      throw new BizException(ErrorCode.SUPPLIER_PORTAL_USER_STATUS_INVALID);
    }
    // 改密后所有旧刷新令牌失效；当前访问令牌按 TTL 自然过期
    refreshTokenMapper.revokeAllForUser(portalUserId);
    auditFacade.record(
        AuditAction.SUPPLIER_PORTAL_PASSWORD_CHANGE,
        AuditTargetType.SUPPLIER_PORTAL_USER,
        portalUserId,
        Map.of("supplierId", user.getSupplierId()));
  }

  @Transactional(readOnly = true)
  public SupplierPortalUser validateForRequest(long portalUserId) {
    // 账号与供应商档案都启用才放行：停用供应商后，已签发的访问令牌在下一次请求即失效。
    SupplierPortalUser user = userMapper.findEnabledById(portalUserId).orElse(null);
    if (user == null || user.getStatus() != SupplierPortalUserStatus.ACTIVE) {
      return null;
    }
    return user;
  }

  @Transactional(readOnly = true)
  public SupplierPortalUser findById(long id) {
    return userMapper
        .findById(id)
        .orElseThrow(() -> new BizException(ErrorCode.SUPPLIER_PORTAL_USER_NOT_FOUND));
  }
}
