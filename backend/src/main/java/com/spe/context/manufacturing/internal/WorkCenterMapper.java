package com.spe.context.manufacturing.internal;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/** 工作中心 Mapper。 */
@Mapper
public interface WorkCenterMapper extends BaseMapper<WorkCenter> {

  String COLUMNS =
      "id, company_id, plant_id, code, name, capacity_per_day, hourly_rate, status, version,"
          + " created_at, updated_at";

  @Select(
      "<script>SELECT " + COLUMNS + " FROM work_center "
          + "<where>"
          + "<if test=\"companyId != null\"> AND company_id = #{companyId} </if>"
          + "<if test=\"plantId != null\"> AND plant_id = #{plantId} </if>"
          + "<if test=\"status != null\"> AND status = #{status} </if>"
          + "</where>"
          + " ORDER BY code LIMIT #{size} OFFSET #{offset}</script>")
  List<WorkCenter> findPage(
      @Param("companyId") Long companyId,
      @Param("plantId") Long plantId,
      @Param("status") WorkCenterStatus status,
      @Param("offset") long offset,
      @Param("size") int size);

  @Select(
      """
      <script>
      SELECT COUNT(*) FROM work_center
      <where>
        <if test="companyId != null">AND company_id = #{companyId}</if>
        <if test="plantId != null">AND plant_id = #{plantId}</if>
        <if test="status != null">AND status = #{status}</if>
      </where>
      </script>
      """)
  long countBy(
      @Param("companyId") Long companyId,
      @Param("plantId") Long plantId,
      @Param("status") WorkCenterStatus status);

  @Select("SELECT " + COLUMNS + " FROM work_center WHERE id = #{id}")
  Optional<WorkCenter> findById(@Param("id") long id);

  @Select(
      "SELECT " + COLUMNS + " FROM work_center"
          + " WHERE company_id = #{companyId} AND plant_id = #{plantId} AND status = 'ACTIVE'"
          + " ORDER BY code")
  List<WorkCenter> findActiveByPlant(
      @Param("companyId") long companyId, @Param("plantId") long plantId);

  @Select(
      "<script>SELECT " + COLUMNS + " FROM work_center WHERE id IN "
          + "<foreach collection=\"ids\" item=\"id\" open=\"(\" separator=\",\" close=\")\">#{id}</foreach>"
          + "</script>")
  List<WorkCenter> findByIds(@Param("ids") Collection<Long> ids);

  @Update(
      """
      UPDATE work_center SET code = #{code}, name = #{name}, capacity_per_day = #{capacityPerDay},
             hourly_rate = #{hourlyRate}, version = version + 1
      WHERE id = #{id} AND version = #{version}
      """)
  int update(
      @Param("id") long id,
      @Param("code") String code,
      @Param("name") String name,
      @Param("capacityPerDay") java.math.BigDecimal capacityPerDay,
      @Param("hourlyRate") java.math.BigDecimal hourlyRate,
      @Param("version") int version);

  @Update(
      "UPDATE work_center SET status = #{status}, version = version + 1"
          + " WHERE id = #{id} AND version = #{version}")
  int changeStatus(
      @Param("id") long id,
      @Param("status") WorkCenterStatus status,
      @Param("version") int version);

  /** 已下达/生产中工单未完工工序的剩余负荷（分钟）。 */
  @Select(
      """
      SELECT o.work_center_id AS workCenterId,
             COUNT(*) AS openOperations,
             COALESCE(SUM((o.planned_qty - o.completed_qty - o.scrap_qty) * o.run_minutes_per_unit
                          + CASE WHEN o.started_at IS NULL THEN o.setup_minutes ELSE 0 END), 0)
               AS remainingMinutes
      FROM work_order_operation o
      JOIN work_order w ON w.id = o.work_order_id
      WHERE w.company_id = #{companyId} AND w.plant_id = #{plantId}
        AND w.status IN ('RELEASED', 'IN_PROGRESS')
        AND o.status <> 'COMPLETED'
      GROUP BY o.work_center_id
      """)
  List<WorkCenterLoadRow> loadByPlant(
      @Param("companyId") long companyId, @Param("plantId") long plantId);
}
