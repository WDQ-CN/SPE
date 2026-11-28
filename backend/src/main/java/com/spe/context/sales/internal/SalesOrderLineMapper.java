package com.spe.context.sales.internal;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.util.List;
import java.util.Optional;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/** 销售订单行 Mapper。 */
@Mapper
public interface SalesOrderLineMapper extends BaseMapper<SalesOrderLine> {

  String COLUMNS =
      "id, order_id, line_no, item_id, qty, uom, unit_price, discount_rate, tax_rate,"
          + " net_amount, tax_amount, shipped_qty, invoiced_qty";

  @Select("SELECT " + COLUMNS + " FROM sales_order_line WHERE order_id = #{orderId} ORDER BY line_no")
  List<SalesOrderLine> findByOrderId(@Param("orderId") long orderId);

  @Select(
      "SELECT " + COLUMNS + " FROM sales_order_line WHERE id = #{id} AND order_id = #{orderId}")
  Optional<SalesOrderLine> findByIdAndOrder(
      @Param("id") long id, @Param("orderId") long orderId);

  /** MRP 需求：已确认/部分发货订单的未发货剩余量，按物料聚合。 */
  @Select(
      """
      SELECT l.item_id AS itemId, COALESCE(SUM(l.qty - l.shipped_qty), 0) AS remainingQty
      FROM sales_order_line l
      JOIN sales_order o ON o.id = l.order_id
      WHERE o.company_id = #{companyId}
        AND o.status IN ('CONFIRMED', 'PARTIAL_SHIPPED')
        AND l.qty > l.shipped_qty
      GROUP BY l.item_id
      ORDER BY l.item_id
      """)
  List<SalesOpenDemandRow> sumOpenDemand(@Param("companyId") long companyId);

  /** ATP 评估：已确认需求需排除正在评估的订单，避免把本单需求重复扣一次。 */
  @Select(
      """
      SELECT l.item_id AS itemId, COALESCE(SUM(l.qty - l.shipped_qty), 0) AS remainingQty
      FROM sales_order_line l
      JOIN sales_order o ON o.id = l.order_id
      WHERE o.company_id = #{companyId}
        AND o.status IN ('CONFIRMED', 'PARTIAL_SHIPPED')
        AND o.id != #{excludeOrderId}
        AND l.qty > l.shipped_qty
      GROUP BY l.item_id
      ORDER BY l.item_id
      """)
  List<SalesOpenDemandRow> sumOpenDemandExcluding(
      @Param("companyId") long companyId, @Param("excludeOrderId") long excludeOrderId);

  @Update(
      """
      UPDATE sales_order_line
      SET shipped_qty = shipped_qty + #{qty}
      WHERE id = #{id} AND order_id = #{orderId} AND shipped_qty + #{qty} <= qty
      """)
  int increaseShipped(
      @Param("id") long id,
      @Param("orderId") long orderId,
      @Param("qty") java.math.BigDecimal qty);

  @Update(
      """
      UPDATE sales_order_line
      SET invoiced_qty = invoiced_qty + #{qty}
      WHERE id = #{id} AND order_id = #{orderId}
        AND invoiced_qty + #{qty} <= shipped_qty
      """)
  int increaseInvoiced(
      @Param("id") long id,
      @Param("orderId") long orderId,
      @Param("qty") java.math.BigDecimal qty);
}
