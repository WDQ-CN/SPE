package com.spe.context.manufacturing.internal;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/** 工单组件 Mapper。 */
@Mapper
public interface WorkOrderComponentMapper extends BaseMapper<WorkOrderComponent> {

  String COLUMNS =
      "id, work_order_id, line_no, bom_line_id, component_item_id, qty_required, uom, issued_qty";

  @Select(
      "SELECT " + COLUMNS + " FROM work_order_component WHERE work_order_id = #{workOrderId}"
          + " ORDER BY line_no")
  List<WorkOrderComponent> findByWorkOrderId(@Param("workOrderId") long workOrderId);

  @Select(
      "SELECT " + COLUMNS + " FROM work_order_component"
          + " WHERE id = #{id} AND work_order_id = #{workOrderId}")
  Optional<WorkOrderComponent> findByIdAndWorkOrder(
      @Param("id") long id, @Param("workOrderId") long workOrderId);

  /** MRP 相关需求：未下达/已下达工单中尚未领用的组件数量，按物料聚合。 */
  @Select(
      """
      SELECT c.component_item_id AS itemId, COALESCE(SUM(c.qty_required - c.issued_qty), 0) AS qty
      FROM work_order_component c
      JOIN work_order w ON w.id = c.work_order_id
      WHERE w.company_id = #{companyId} AND w.plant_id = #{plantId}
        AND w.status IN ('RELEASED', 'IN_PROGRESS')
        AND c.qty_required > c.issued_qty
      GROUP BY c.component_item_id
      ORDER BY c.component_item_id
      """)
  List<OpenWorkOrderDemandRow> sumOpenDemand(
      @Param("companyId") long companyId, @Param("plantId") long plantId);

  /** MRP 相关需求：已创建但未下达工单按冻结 BOM 预展开的组件需求。 */
  @Select(
      """
      SELECT bl.component_item_id AS itemId, COALESCE(SUM(w.qty * bl.qty), 0) AS qty
      FROM work_order w
      JOIN bom_line bl ON bl.bom_id = w.bom_id
      WHERE w.company_id = #{companyId} AND w.plant_id = #{plantId} AND w.status = 'CREATED'
      GROUP BY bl.component_item_id
      ORDER BY bl.component_item_id
      """)
  List<OpenWorkOrderDemandRow> sumPlannedBomDemand(
      @Param("companyId") long companyId, @Param("plantId") long plantId);

  @Update(
      """
      UPDATE work_order_component SET issued_qty = issued_qty + #{qty}
      WHERE id = #{id} AND work_order_id = #{workOrderId} AND issued_qty + #{qty} <= qty_required
      """)
  int increaseIssued(
      @Param("id") long id,
      @Param("workOrderId") long workOrderId,
      @Param("qty") BigDecimal qty);
}
