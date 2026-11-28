package com.spe.context.inventory.internal;

import com.spe.context.inventory.api.InventoryAvailabilityFacade;
import java.math.BigDecimal;
import java.util.Collection;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** 库存可用量门面实现：按公司/工厂/物料汇总扣除预留与冻结后的余额。 */
@Component
@RequiredArgsConstructor
class InventoryAvailabilityFacadeImpl implements InventoryAvailabilityFacade {

  private final InventoryStockMapper stockMapper;

  @Override
  public BigDecimal availableQty(long companyId, long plantId, long itemId) {
    return stockMapper.sumAvailableByPlantAndItem(companyId, plantId, itemId);
  }

  @Override
  public Map<Long, BigDecimal> availableQtyByCompany(
      long companyId, Collection<Long> itemIds) {
    if (itemIds == null || itemIds.isEmpty()) {
      return Map.of();
    }
    return stockMapper.sumAvailableByCompanyItems(companyId, itemIds).stream()
        .collect(Collectors.toMap(ItemAvailableQty::itemId, ItemAvailableQty::availableQty));
  }
}
