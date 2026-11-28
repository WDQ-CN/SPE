package com.spe.context.system.internal.portal;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.util.Optional;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/** 供应商门户账号 Mapper。 */
@Mapper
public interface SupplierPortalUserMapper extends BaseMapper<SupplierPortalUser> {

  String COLUMNS =
      "id, supplier_id, login_name, password_hash, status, failed_attempts, locked_until,"
          + " last_login_at, version, created_at";

  /** 带表别名的列：与 supplier 联查时避免 id/status 歧义。 */
  String COLUMNS_ALIASED =
      "u.id, u.supplier_id, u.login_name, u.password_hash, u.status, u.failed_attempts,"
          + " u.locked_until, u.last_login_at, u.version, u.created_at";

  /**
   * 登录只查「账号启用 + 供应商档案启用」的账号。供应商被停用后不能继续登录，
   * 也不必等访问令牌 TTL 到期才失效。
   *
   * <p>供应商上下文通过 system.api 依赖本模块，反向注入 SupplierQueryFacade 会构成上下文环；
   * 这里用同库 join 读取档案状态（与 V3 supplier.status 的 ENABLED 口径一致）。
   */
  @Select(
      "SELECT "
          + COLUMNS_ALIASED
          + " FROM supplier_portal_user u JOIN supplier s ON s.id = u.supplier_id"
          + " WHERE u.login_name = #{loginName} AND s.status = 'ENABLED'")
  Optional<SupplierPortalUser> findByLoginNameForAuth(@Param("loginName") String loginName);

  @Select("SELECT " + COLUMNS + " FROM supplier_portal_user WHERE id = #{id}")
  Optional<SupplierPortalUser> findById(@Param("id") long id);

  /** 请求期与刷新令牌使用：账号与供应商档案都必须启用。 */
  @Select(
      "SELECT "
          + COLUMNS_ALIASED
          + " FROM supplier_portal_user u JOIN supplier s ON s.id = u.supplier_id"
          + " WHERE u.id = #{id} AND s.status = 'ENABLED'")
  Optional<SupplierPortalUser> findEnabledById(@Param("id") long id);

  @Update(
      "UPDATE supplier_portal_user SET last_login_at = CURRENT_TIMESTAMP(3), version = version + 1"
          + " WHERE id = #{id}")
  int updateLastLogin(@Param("id") long id);

  @Update(
      "UPDATE supplier_portal_user SET password_hash = #{passwordHash}, version = version + 1"
          + " WHERE id = #{id} AND status = 'ACTIVE'")
  int updatePasswordHash(@Param("id") long id, @Param("passwordHash") String passwordHash);
}
