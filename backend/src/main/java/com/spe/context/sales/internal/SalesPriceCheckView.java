package com.spe.context.sales.internal;

import java.math.BigDecimal;
import java.util.List;

/** 销售订单最低毛利检查结果。 */
public record SalesPriceCheckView(
    boolean sufficient, BigDecimal minMarginRate, List<Violation> violations) {

  /** 低于最低毛利的订单行。 */
  public record Violation(
      long lineId,
      long itemId,
      String itemCode,
      BigDecimal unitPrice,
      BigDecimal floorPrice,
      BigDecimal marginRate) {}
}
