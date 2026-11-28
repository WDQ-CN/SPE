package com.spe.context.sales.api;

import java.math.BigDecimal;
import java.util.List;

/** 销售批次去向只读门面：质量召回按批次反查已发货客户，不直接依赖销售表。 */
public interface SalesLotTraceFacade {

  List<ShippedLotCustomer> findShippedCustomers(long companyId, long itemId, String lotNo);

  /** 某批次流向的客户聚合；数量为未取消发货行的合计。 */
  record ShippedLotCustomer(
      long customerId,
      String customerCode,
      String customerName,
      int shipmentCount,
      BigDecimal shippedQty) {}
}
