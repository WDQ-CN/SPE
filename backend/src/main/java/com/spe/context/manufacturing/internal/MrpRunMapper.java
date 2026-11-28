package com.spe.context.manufacturing.internal;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/** MRP 运行 Mapper。 */
@Mapper
public interface MrpRunMapper extends BaseMapper<MrpRun> {

  String COLUMNS =
      "id, run_no, company_id, plant_id, status, demand_item_count, planned_order_count,"
          + " error_message, created_by, created_at, completed_at";

  @Select("SELECT " + COLUMNS + " FROM mrp_run WHERE id = #{id}")
  Optional<MrpRun> findById(@Param("id") long id);

  @Select(
      "<script>SELECT " + COLUMNS + " FROM mrp_run"
          + "<where><if test=\"companyId != null\">AND company_id = #{companyId}</if>"
          + "<if test=\"plantId != null\">AND plant_id = #{plantId}</if></where>"
          + " ORDER BY id DESC LIMIT #{size} OFFSET #{offset}</script>")
  List<MrpRun> findPage(
      @Param("companyId") Long companyId,
      @Param("plantId") Long plantId,
      @Param("offset") long offset,
      @Param("size") int size);

  @Select(
      "<script>SELECT COUNT(*) FROM mrp_run"
          + "<where><if test=\"companyId != null\">AND company_id = #{companyId}</if>"
          + "<if test=\"plantId != null\">AND plant_id = #{plantId}</if></where>"
          + "</script>")
  long countBy(@Param("companyId") Long companyId, @Param("plantId") Long plantId);

  @Update(
      """
      UPDATE mrp_run
      SET status = 'COMPLETED', demand_item_count = #{demandItemCount},
          planned_order_count = #{plannedOrderCount}, completed_at = #{now}
      WHERE id = #{id} AND status = 'RUNNING'
      """)
  int markCompleted(
      @Param("id") long id,
      @Param("demandItemCount") int demandItemCount,
      @Param("plannedOrderCount") int plannedOrderCount,
      @Param("now") LocalDateTime now);

  @Update(
      """
      UPDATE mrp_run
      SET status = 'FAILED', error_message = #{errorMessage}, completed_at = #{now}
      WHERE id = #{id} AND status = 'RUNNING'
      """)
  int markFailed(
      @Param("id") long id, @Param("errorMessage") String errorMessage, @Param("now") LocalDateTime now);
}
