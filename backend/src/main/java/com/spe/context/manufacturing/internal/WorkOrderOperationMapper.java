package com.spe.context.manufacturing.internal;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/** 工单工序 Mapper。 */
@Mapper
public interface WorkOrderOperationMapper extends BaseMapper<WorkOrderOperation> {

  String COLUMNS =
      "id, work_order_id, op_no, name, work_center_id, status, planned_qty, completed_qty,"
          + " scrap_qty, setup_minutes, run_minutes_per_unit, started_at, completed_at";

  @Select(
      "SELECT " + COLUMNS + " FROM work_order_operation WHERE work_order_id = #{workOrderId}"
          + " ORDER BY op_no")
  List<WorkOrderOperation> findByWorkOrderId(@Param("workOrderId") long workOrderId);

  @Select(
      "SELECT " + COLUMNS + " FROM work_order_operation"
          + " WHERE id = #{id} AND work_order_id = #{workOrderId}")
  Optional<WorkOrderOperation> findByIdAndWorkOrder(
      @Param("id") long id, @Param("workOrderId") long workOrderId);

  @Select(
      "SELECT " + COLUMNS + " FROM work_order_operation"
          + " WHERE id = #{id} AND work_order_id = #{workOrderId} FOR UPDATE")
  Optional<WorkOrderOperation> lockByIdAndWorkOrder(
      @Param("id") long id, @Param("workOrderId") long workOrderId);

  @Select(
      "SELECT COUNT(*) FROM work_order_operation"
          + " WHERE work_order_id = #{workOrderId} AND op_no < #{opNo} AND status <> 'COMPLETED'")
  long countIncompleteBefore(
      @Param("workOrderId") long workOrderId, @Param("opNo") int opNo);

  /** 前道已完工工序的最小良品数；无前道时返回 null。 */
  @Select(
      "SELECT MIN(completed_qty) FROM work_order_operation"
          + " WHERE work_order_id = #{workOrderId} AND op_no < #{opNo} AND status = 'COMPLETED'")
  BigDecimal minCompletedBefore(
      @Param("workOrderId") long workOrderId, @Param("opNo") int opNo);

  @Select(
      "SELECT COUNT(*) FROM work_order_operation"
          + " WHERE work_order_id = #{workOrderId} AND status <> 'COMPLETED'")
  long countIncomplete(@Param("workOrderId") long workOrderId);

  /**
   * 报工累加：`completed_qty + scrap_qty + 本次 <= planned_qty` 是并发最终防线；
   * 0 行表示已被并发报工抢先或状态已完工（2618）。
   */
  @Update(
      """
      UPDATE work_order_operation
      SET status = IF(completed_qty + scrap_qty + #{qtyGood} + #{qtyScrap} >= planned_qty,
                      'COMPLETED', 'IN_PROGRESS'),
          completed_at = IF(completed_qty + scrap_qty + #{qtyGood} + #{qtyScrap} >= planned_qty,
                            #{now}, completed_at),
          completed_qty = completed_qty + #{qtyGood},
          scrap_qty = scrap_qty + #{qtyScrap},
          started_at = COALESCE(started_at, #{now})
      WHERE id = #{id} AND work_order_id = #{workOrderId} AND status <> 'COMPLETED'
        AND completed_qty + scrap_qty + #{qtyGood} + #{qtyScrap} <= planned_qty
      """)
  int report(
      @Param("id") long id,
      @Param("workOrderId") long workOrderId,
      @Param("qtyGood") BigDecimal qtyGood,
      @Param("qtyScrap") BigDecimal qtyScrap,
      @Param("now") LocalDateTime now);
}
