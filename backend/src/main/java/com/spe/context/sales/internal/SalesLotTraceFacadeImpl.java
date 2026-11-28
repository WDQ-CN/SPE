package com.spe.context.sales.internal;

import com.spe.context.sales.api.SalesLotTraceFacade;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** 批次去向门面实现：只读聚合，不复制发货/客户表。 */
@Component
@RequiredArgsConstructor
class SalesLotTraceFacadeImpl implements SalesLotTraceFacade {

  private final SalesLotTraceMapper traceMapper;

  @Override
  public List<ShippedLotCustomer> findShippedCustomers(long companyId, long itemId, String lotNo) {
    return traceMapper.findShippedCustomers(companyId, itemId, lotNo);
  }
}
