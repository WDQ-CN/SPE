package com.spe.context.sales.internal;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.util.List;
import java.util.Optional;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/** 销售发货行 Mapper。 */
@Mapper
public interface SalesShipmentLineMapper extends BaseMapper<SalesShipmentLine> {

  String COLUMNS =
      "id, shipment_id, line_no, order_line_id, item_id, lot_no, location_id, qty,"
          + " cost_unit, cost_amount, returned_qty";

  @Select(
      "SELECT " + COLUMNS + " FROM sales_shipment_line WHERE shipment_id = #{shipmentId}"
          + " ORDER BY line_no")
  List<SalesShipmentLine> findByShipmentId(@Param("shipmentId") long shipmentId);

  @Select(
      "SELECT " + COLUMNS + " FROM sales_shipment_line WHERE id = #{id} AND shipment_id = #{shipmentId}")
  Optional<SalesShipmentLine> findByIdAndShipment(
      @Param("id") long id, @Param("shipmentId") long shipmentId);

  @Update(
      """
      UPDATE sales_shipment_line
      SET cost_unit = #{costUnit}, cost_amount = #{costAmount}
      WHERE id = #{id}
      """)
  int updateCost(
      @Param("id") long id,
      @Param("costUnit") java.math.BigDecimal costUnit,
      @Param("costAmount") java.math.BigDecimal costAmount);

  @Update(
      """
      UPDATE sales_shipment_line
      SET returned_qty = returned_qty + #{qty}
      WHERE id = #{id} AND returned_qty + #{qty} <= qty
      """)
  int increaseReturned(
      @Param("id") long id, @Param("qty") java.math.BigDecimal qty);

  /**
   * 按物料 + 发货月份（YYYY-MM）汇总已发货数量，供预测准确率回算（MFG-010）。
   * 取消单不计；WHERE 用发货时间范围以便命中 (company_id, shipped_at) 索引。
   */
  @Select(
      """
      <script>
      SELECT l.item_id AS itemId, DATE_FORMAT(s.shipped_at, '%Y-%m') AS period,
             COALESCE(SUM(l.qty), 0) AS qty
      FROM sales_shipment_line l
      JOIN sales_shipment s ON s.id = l.shipment_id
      WHERE s.company_id = #{companyId}
        AND s.status IN ('SHIPPED', 'DELIVERED')
        AND s.shipped_at &gt;= #{fromDate}
        AND s.shipped_at &lt; #{toDateExclusive}
      GROUP BY l.item_id, DATE_FORMAT(s.shipped_at, '%Y-%m')
      ORDER BY l.item_id, period
      </script>
      """)
  List<ShippedPeriodRow> sumShippedByPeriod(
      @Param("companyId") long companyId,
      @Param("fromDate") java.time.LocalDateTime fromDate,
      @Param("toDateExclusive") java.time.LocalDateTime toDateExclusive);

  record ShippedPeriodRow(long itemId, String period, java.math.BigDecimal qty) {}
}
