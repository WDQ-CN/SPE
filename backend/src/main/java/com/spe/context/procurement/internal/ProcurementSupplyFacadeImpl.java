package com.spe.context.procurement.internal;

import com.spe.context.procurement.api.ProcurementSupplyFacade;
import java.math.BigDecimal;
import java.util.Collection;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** 采购在途门面实现：APPROVED/SENT/PARTIAL_RECEIVED 且未收货的数量。 */
@Component
@RequiredArgsConstructor
class ProcurementSupplyFacadeImpl implements ProcurementSupplyFacade {

  private final PurchaseOrderLineMapper lineMapper;

  @Override
  public BigDecimal openOrderQty(long companyId, long plantId, long itemId) {
    return lineMapper.sumOpenQty(companyId, plantId, itemId);
  }

  @Override
  public Map<Long, BigDecimal> openOrderQtyByCompany(
      long companyId, Collection<Long> itemIds) {
    if (itemIds == null || itemIds.isEmpty()) {
      return Map.of();
    }
    return lineMapper.sumOpenQtyByCompany(companyId, itemIds).stream()
        .collect(Collectors.toMap(ItemOpenOrderQty::itemId, ItemOpenOrderQty::openQty));
  }
}
