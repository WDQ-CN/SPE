package com.spe.context.finance.internal;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * 现金流量表（直接法，FIN-014 收口）：以收付款/处置映射的现金科目为口径，
 * 按凭证来源分类为经营/投资/筹资；无法归类的现金分录单列 OTHER，保证期初 + 净变动 = 期末。
 */
public record CashFlowView(
    long companyId,
    LocalDate from,
    LocalDate to,
    BigDecimal openingBalance,
    BigDecimal operatingInflow,
    BigDecimal operatingOutflow,
    BigDecimal operatingNet,
    BigDecimal investingInflow,
    BigDecimal investingOutflow,
    BigDecimal investingNet,
    BigDecimal financingInflow,
    BigDecimal financingOutflow,
    BigDecimal financingNet,
    BigDecimal otherNet,
    BigDecimal netChange,
    BigDecimal closingBalance,
    boolean reconciled,
    List<Row> rows) {

  public record Row(
      String sourceType,
      String category,
      BigDecimal inflow,
      BigDecimal outflow,
      BigDecimal net) {}
}
