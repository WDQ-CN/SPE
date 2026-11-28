package com.spe.context.sales.internal;

import java.math.BigDecimal;
import java.util.List;

/** 销售订单 ATP 评估（docs/erp/35，O2C-002）：可用量 = 库存可用 + 采购在途 - 已确认订单需求。 */
public record SalesOrderAtpView(long orderId, boolean sufficient, List<Item> items) {

  public record Item(
      long itemId,
      String itemCode,
      String itemName,
      BigDecimal requiredQty,
      BigDecimal availableQty,
      BigDecimal shortageQty) {}
}
