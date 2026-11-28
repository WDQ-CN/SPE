package com.spe.context.sales.internal;

import com.spe.context.sales.api.SalesDemandFacade;
import com.spe.context.sales.api.SalesDemandLine;
import com.spe.context.sales.api.SalesShippedPeriod;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** 销售需求门面实现：只读聚合，不复制销售订单表。 */
@Component
@RequiredArgsConstructor
class SalesDemandFacadeImpl implements SalesDemandFacade {

  private final SalesOrderLineMapper lineMapper;
  private final SalesShipmentLineMapper shipmentLineMapper;

  @Override
  public List<SalesDemandLine> openDemand(long companyId) {
    return lineMapper.sumOpenDemand(companyId).stream()
        .map(row -> new SalesDemandLine(row.itemId(), row.remainingQty()))
        .toList();
  }

  @Override
  public List<SalesShippedPeriod> shippedByPeriod(
      long companyId, String fromPeriod, String toPeriod) {
    java.time.LocalDate from = java.time.LocalDate.parse(fromPeriod + "-01");
    java.time.LocalDate toExclusive = java.time.LocalDate.parse(toPeriod + "-01").plusMonths(1);
    return shipmentLineMapper
        .sumShippedByPeriod(
            companyId, from.atStartOfDay(), toExclusive.atStartOfDay())
        .stream()
        .map(row -> new SalesShippedPeriod(row.itemId(), row.period(), row.qty()))
        .toList();
  }
}
