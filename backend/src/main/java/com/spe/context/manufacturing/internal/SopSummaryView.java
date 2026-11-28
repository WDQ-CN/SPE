package com.spe.context.manufacturing.internal;

import java.math.BigDecimal;
import java.util.List;

/** S&OP 供需对比。 */
public record SopSummaryView(
    long companyId,
    String period,
    BigDecimal totalForecast,
    BigDecimal totalSupply,
    BigDecimal totalGap,
    List<Item> items) {

  public record Item(
      long itemId,
      String itemCode,
      String itemName,
      BigDecimal forecastQty,
      BigDecimal openSalesDemand,
      BigDecimal availableQty,
      BigDecimal openPurchaseQty,
      BigDecimal openWorkOrderQty,
      BigDecimal supplyQty,
      BigDecimal gapQty,
      String status) {}
}
