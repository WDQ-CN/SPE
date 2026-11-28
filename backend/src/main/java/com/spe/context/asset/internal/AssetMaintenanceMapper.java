package com.spe.context.asset.internal;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/** 资产维修 Mapper。 */
@Mapper
public interface AssetMaintenanceMapper extends BaseMapper<AssetMaintenance> {

  String COLUMNS =
      "id, order_no, company_id, asset_id, maintenance_type, description, planned_date, status,"
          + " cost, parts_cost, other_cost, currency, started_at, completed_at, created_by,"
          + " created_at";

  String VIEW_COLUMNS =
      "m.id, m.order_no AS orderNo, m.company_id AS companyId, m.asset_id AS assetId,"
          + " a.asset_no AS assetNo, a.name AS assetName, m.maintenance_type AS maintenanceType,"
          + " m.description, m.planned_date AS plannedDate, m.status, m.cost,"
          + " m.parts_cost AS partsCost, m.other_cost AS otherCost, m.currency,"
          + " m.started_at AS startedAt, m.completed_at AS completedAt,"
          + " m.created_at AS createdAt";

  String SEARCH_CONDITION =
      """
      <where>
        <if test="companyId != null">AND m.company_id = #{companyId}</if>
        <if test="assetId != null">AND m.asset_id = #{assetId}</if>
        <if test="status != null">AND m.status = #{status}</if>
      </where>
      """;

  @Select(
      "<script>SELECT " + VIEW_COLUMNS + " FROM asset_maintenance m"
          + " JOIN fixed_asset a ON a.id = m.asset_id " + SEARCH_CONDITION
          + " ORDER BY m.planned_date DESC, m.id DESC LIMIT #{size} OFFSET #{offset}</script>")
  List<AssetMaintenanceView> findPage(
      @Param("companyId") Long companyId,
      @Param("assetId") Long assetId,
      @Param("status") AssetMaintenanceStatus status,
      @Param("offset") long offset,
      @Param("size") int size);

  @Select("<script>SELECT COUNT(*) FROM asset_maintenance m " + SEARCH_CONDITION + "</script>")
  long countBy(
      @Param("companyId") Long companyId,
      @Param("assetId") Long assetId,
      @Param("status") AssetMaintenanceStatus status);

  @Select(
      "SELECT " + VIEW_COLUMNS + " FROM asset_maintenance m"
          + " JOIN fixed_asset a ON a.id = m.asset_id WHERE m.id = #{id}")
  Optional<AssetMaintenanceView> findViewById(@Param("id") long id);

  @Select("SELECT " + COLUMNS + " FROM asset_maintenance WHERE id = #{id}")
  Optional<AssetMaintenance> findById(@Param("id") long id);

  @Select("SELECT " + COLUMNS + " FROM asset_maintenance WHERE id = #{id} FOR UPDATE")
  Optional<AssetMaintenance> lockById(@Param("id") long id);

  @Update(
      """
      UPDATE asset_maintenance SET status = 'IN_PROGRESS', started_at = #{now}
      WHERE id = #{id} AND status = 'PLANNED'
      """)
  int markStarted(@Param("id") long id, @Param("now") LocalDateTime now);

  @Update(
      """
      UPDATE asset_maintenance
      SET status = 'COMPLETED', other_cost = #{otherCost},
          cost = parts_cost + #{otherCost}, completed_at = #{now}
      WHERE id = #{id} AND status = 'IN_PROGRESS'
      """)
  int markCompleted(
      @Param("id") long id,
      @Param("otherCost") java.math.BigDecimal otherCost,
      @Param("now") LocalDateTime now);

  /**
   * 领料后累计备件成本并同步合计。
   *
   * <p>⚠️ `cost = cost + amount` 而不是 `cost = parts_cost + ...`：MySQL 的 SET 按书写顺序求值，
   * 右侧若引用刚更新的 `parts_cost` 会拿到新值，导致合计被加两次（首次实测 100 变成 200）。
   */
  @Update(
      """
      UPDATE asset_maintenance
      SET parts_cost = parts_cost + #{amount}, cost = cost + #{amount}
      WHERE id = #{id}
      """)
  int addPartsCost(
      @Param("id") long id, @Param("amount") java.math.BigDecimal amount);

  @Update(
      """
      UPDATE asset_maintenance SET status = 'CANCELED', completed_at = #{now}
      WHERE id = #{id} AND status = 'PLANNED'
      """)
  int markCanceled(@Param("id") long id, @Param("now") LocalDateTime now);
}
