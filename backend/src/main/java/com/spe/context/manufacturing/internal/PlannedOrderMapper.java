package com.spe.context.manufacturing.internal;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/** 计划订单 Mapper。 */
@Mapper
public interface PlannedOrderMapper extends BaseMapper<PlannedOrder> {

  String COLUMNS =
      "id, run_id, company_id, plant_id, item_id, order_type, qty, uom, level_no, gross_qty,"
          + " on_hand_qty, scheduled_qty, status, work_order_id, firmed_at, canceled_at, created_at";

  @Select(
      "SELECT " + COLUMNS + " FROM planned_order WHERE run_id = #{runId}"
          + " ORDER BY level_no, item_id")
  List<PlannedOrder> findByRunId(@Param("runId") long runId);

  @Select("SELECT " + COLUMNS + " FROM planned_order WHERE id = #{id}")
  Optional<PlannedOrder> findById(@Param("id") long id);

  @Select("SELECT " + COLUMNS + " FROM planned_order WHERE id = #{id} FOR UPDATE")
  Optional<PlannedOrder> lockById(@Param("id") long id);

  @Update(
      """
      UPDATE planned_order
      SET status = 'FIRMED', work_order_id = #{workOrderId}, firmed_at = #{now}
      WHERE id = #{id} AND status = 'PLANNED'
      """)
  int markFirmed(
      @Param("id") long id, @Param("workOrderId") long workOrderId, @Param("now") LocalDateTime now);

  @Update(
      """
      UPDATE planned_order SET status = 'CANCELED', canceled_at = #{now}
      WHERE id = #{id} AND status = 'PLANNED'
      """)
  int markCanceled(@Param("id") long id, @Param("now") LocalDateTime now);

  /** 新一轮 MRP 取代同公司/工厂尚未执行的计划订单，避免跨运行重复投产/采购。 */
  @Update(
      "UPDATE planned_order SET status = 'SUPERSEDED'"
          + " WHERE company_id = #{companyId} AND plant_id = #{plantId} AND status = 'PLANNED'")
  int supersedePlanned(
      @Param("companyId") long companyId, @Param("plantId") long plantId);
}
