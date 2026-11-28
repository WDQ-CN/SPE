package com.spe.context.procurement.api;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.Map;

/** 采购在途只读门面（MRP/ATP 净算用）：未收货的采购订单剩余量。 */
public interface ProcurementSupplyFacade {

  BigDecimal openOrderQty(long companyId, long plantId, long itemId);

  /** 按公司+物料批量汇总在途量；缺省物料不在 Map 中。 */
  Map<Long, BigDecimal> openOrderQtyByCompany(long companyId, Collection<Long> itemIds);
}
