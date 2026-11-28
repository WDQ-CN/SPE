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

/** 工单 Mapper。 */
@Mapper
public interface WorkOrderMapper extends BaseMapper<WorkOrder> {

  String COLUMNS =
      "id, order_no, company_id, plant_id, item_id, bom_id, qty, status, material_cost, labor_cost,"
          + " received_qty, version, created_by, created_at, released_at, completed_at";

  String SEARCH_CONDITION =
      """
      <where>
        <if test="companyId != null">AND company_id = #{companyId}</if>
        <if test="plantId != null">AND plant_id = #{plantId}</if>
        <if test="status != null">AND status = #{status}</if>
      </where>
      """;

  @Select(
      "<script>SELECT " + COLUMNS + " FROM work_order " + SEARCH_CONDITION
          + " ORDER BY id DESC LIMIT #{size} OFFSET #{offset}</script>")
  List<WorkOrder> findPage(
      @Param("companyId") Long companyId,
      @Param("plantId") Long plantId,
      @Param("status") WorkOrderStatus status,
      @Param("offset") long offset,
      @Param("size") int size);

  @Select("<script>SELECT COUNT(*) FROM work_order " + SEARCH_CONDITION + "</script>")
  long countBy(
      @Param("companyId") Long companyId,
      @Param("plantId") Long plantId,
      @Param("status") WorkOrderStatus status);

  @Select("SELECT " + COLUMNS + " FROM work_order WHERE id = #{id}")
  Optional<WorkOrder> findById(@Param("id") long id);

  /** MRP 在制供给：已创建/已下达/生产中工单的未完工数量。 */
  @Select(
      """
      SELECT COALESCE(SUM(qty - received_qty), 0) FROM work_order
      WHERE company_id = #{companyId} AND plant_id = #{plantId} AND item_id = #{itemId}
        AND status IN ('CREATED', 'RELEASED', 'IN_PROGRESS') AND qty > received_qty
      """)
  BigDecimal sumOpenSupply(
      @Param("companyId") long companyId,
      @Param("plantId") long plantId,
      @Param("itemId") long itemId);

  /** S&OP 在制供给：按公司+物料汇总未完工数量。 */
  @Select(
      """
      SELECT item_id AS itemId, COALESCE(SUM(qty - received_qty), 0) AS qty
      FROM work_order
      WHERE company_id = #{companyId}
        AND status IN ('CREATED', 'RELEASED', 'IN_PROGRESS') AND qty > received_qty
      GROUP BY item_id
      """)
  List<OpenSupplyRow> sumOpenSupplyByCompany(@Param("companyId") long companyId);

  record OpenSupplyRow(long itemId, BigDecimal qty) {}

  @Select("SELECT " + COLUMNS + " FROM work_order WHERE id = #{id} FOR UPDATE")
  Optional<WorkOrder> lockById(@Param("id") long id);

  @Update(
      """
      UPDATE work_order SET status = 'RELEASED', released_at = #{now}, version = version + 1
      WHERE id = #{id} AND status = 'CREATED'
      """)
  int markReleased(@Param("id") long id, @Param("now") LocalDateTime now);

  @Update(
      """
      UPDATE work_order SET status = 'IN_PROGRESS', version = version + 1
      WHERE id = #{id} AND status = 'RELEASED'
      """)
  int markInProgress(@Param("id") long id);

  @Update(
      """
      UPDATE work_order
      SET material_cost = material_cost + #{amount}, version = version + 1
      WHERE id = #{id}
      """)
  int addMaterialCost(@Param("id") long id, @Param("amount") BigDecimal amount);

  @Update(
      """
      UPDATE work_order SET labor_cost = labor_cost + #{amount}, version = version + 1
      WHERE id = #{id}
      """)
  int addLaborCost(@Param("id") long id, @Param("amount") BigDecimal amount);

  @Update(
      """
      UPDATE work_order
      SET status = CASE WHEN received_qty + #{qty} >= qty THEN 'COMPLETED' ELSE status END,
          completed_at = CASE WHEN received_qty + #{qty} >= qty THEN #{now} ELSE completed_at END,
          received_qty = received_qty + #{qty},
          version = version + 1
      WHERE id = #{id} AND status = 'IN_PROGRESS' AND received_qty + #{qty} <= qty
      """)
  int increaseReceived(
      @Param("id") long id, @Param("qty") BigDecimal qty, @Param("now") LocalDateTime now);

  @Update(
      """
      UPDATE work_order SET status = 'CLOSED', version = version + 1
      WHERE id = #{id} AND status IN ('COMPLETED','IN_PROGRESS')
      """)
  int markClosed(@Param("id") long id);
}
