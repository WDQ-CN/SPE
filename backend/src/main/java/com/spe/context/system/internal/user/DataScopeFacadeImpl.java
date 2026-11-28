package com.spe.context.system.internal.user;

import com.spe.common.web.BizException;
import com.spe.common.web.ErrorCode;
import com.spe.context.system.api.DataScope;
import com.spe.context.system.api.DataScopeFacade;
import com.spe.context.system.api.DataScopeType;
import com.spe.context.system.api.Role;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** 数据范围解析：按用户主键读取；ADMIN 恒为 ALL（写侧也已禁止给 ADMIN 设置非 ALL）。 */
@Component
@RequiredArgsConstructor
class DataScopeFacadeImpl implements DataScopeFacade {

  private final SysUserMapper sysUserMapper;

  @Override
  public DataScope scopeOf(long userId) {
    SysUser user =
        sysUserMapper
            .findScopeById(userId)
            .orElseThrow(() -> new BizException(ErrorCode.UNAUTHORIZED));
    if (user.getRole() == Role.ADMIN || user.getDataScope() == null) {
      return DataScope.ALL;
    }
    DataScopeType type = user.getDataScope();
    if (type == DataScopeType.ALL) {
      return DataScope.ALL;
    }
    if (user.getDataCompanyId() == null) {
      // 非 ALL 却缺公司属于脏配置；拒绝而不是静默退化为“全部”。
      throw new BizException(ErrorCode.DATA_SCOPE_DENIED, "数据范围配置不完整");
    }
    return new DataScope(
        type, user.getDataCompanyId(), user.getDataPlantId(), user.getDataWarehouseId());
  }
}
