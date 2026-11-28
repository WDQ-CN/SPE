package com.spe.context.inventory.api;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.Map;

/** 库存可用量只读门面（MRP/ATP 净算用）：可用量 = 现有量 - 预留 - 冻结。 */
public interface InventoryAvailabilityFacade {

  BigDecimal availableQty(long companyId, long plantId, long itemId);

  /** 按公司+物料批量汇总可用量；缺省物料不在 Map 中。 */
  Map<Long, BigDecimal> availableQtyByCompany(long companyId, Collection<Long> itemIds);
}
