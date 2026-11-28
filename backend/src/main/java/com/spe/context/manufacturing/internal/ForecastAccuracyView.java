package com.spe.context.manufacturing.internal;

import java.math.BigDecimal;
import java.util.List;

/**
 * 预测准确率回算（MFG-010）：对比需求预测与销售实际发货。
 *
 * <p>MAPE 只统计实际 > 0 的行（实际为 0 时百分比无定义）；偏差 bias =
 * Σ(预测−实际)/Σ实际，正值代表整体高估。MISS 表示有实际无预测，EXCESS 表示有预测无发货。
 */
public record ForecastAccuracyView(
    long companyId,
    String fromPeriod,
    String toPeriod,
    BigDecimal mape,
    BigDecimal bias,
    int comparableRows,
    List<Row> rows) {

  public record Row(
      long itemId,
      String itemCode,
      String itemName,
      String period,
      BigDecimal forecastQty,
      BigDecimal actualQty,
      BigDecimal errorQty,
      BigDecimal ape,
      String status) {}
}
