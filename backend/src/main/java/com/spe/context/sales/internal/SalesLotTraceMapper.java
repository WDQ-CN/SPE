package com.spe.context.sales.internal;

import com.spe.context.sales.api.SalesLotTraceFacade.ShippedLotCustomer;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/** 批次发货去向聚合（召回影响面）。 */
@Mapper
public interface SalesLotTraceMapper {

  @Select(
      """
      SELECT s.customer_id AS customerId, c.code AS customerCode, c.name AS customerName,
             COUNT(DISTINCT s.id) AS shipmentCount, COALESCE(SUM(l.qty), 0) AS shippedQty
      FROM sales_shipment_line l
      JOIN sales_shipment s ON s.id = l.shipment_id
      JOIN customer c ON c.id = s.customer_id
      WHERE s.company_id = #{companyId} AND l.item_id = #{itemId} AND l.lot_no = #{lotNo}
        AND s.status <> 'CANCELED'
      GROUP BY s.customer_id, c.code, c.name
      ORDER BY s.customer_id
      """)
  List<ShippedLotCustomer> findShippedCustomers(
      @Param("companyId") long companyId,
      @Param("itemId") long itemId,
      @Param("lotNo") String lotNo);
}
