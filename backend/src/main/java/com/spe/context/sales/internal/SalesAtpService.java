package com.spe.context.sales.internal;

import com.spe.common.web.BizException;
import com.spe.common.web.ErrorCode;
import com.spe.context.inventory.api.InventoryAvailabilityFacade;
import com.spe.context.masterdata.api.ItemBrief;
import com.spe.context.masterdata.api.MasterDataQueryFacade;
import com.spe.context.procurement.api.ProcurementSupplyFacade;
import java.math.BigDecimal;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** ATP 评估：公司级库存可用 + 采购在途 - 已确认/部分发货订单剩余需求。 */
@Service
@RequiredArgsConstructor
public class SalesAtpService {

  private final SalesOrderMapper orderMapper;
  private final SalesOrderLineMapper lineMapper;
  private final InventoryAvailabilityFacade inventoryAvailabilityFacade;
  private final ProcurementSupplyFacade procurementSupplyFacade;
  private final MasterDataQueryFacade masterDataQueryFacade;

  @Transactional(readOnly = true)
  public SalesOrderAtpView assess(long orderId) {
    SalesOrder order =
        orderMapper
            .findById(orderId)
            .orElseThrow(() -> new BizException(ErrorCode.SALES_ORDER_NOT_FOUND));
    List<SalesOrderLine> lines = lineMapper.findByOrderId(orderId);
    Map<Long, BigDecimal> required = new LinkedHashMap<>();
    for (SalesOrderLine line : lines) {
      required.merge(line.getItemId(), line.getQty(), BigDecimal::add);
    }
    if (required.isEmpty()) {
      return new SalesOrderAtpView(orderId, true, List.of());
    }
    Collection<Long> itemIds = required.keySet();
    Map<Long, BigDecimal> onHand =
        inventoryAvailabilityFacade.availableQtyByCompany(order.getCompanyId(), itemIds);
    Map<Long, BigDecimal> inTransit =
        procurementSupplyFacade.openOrderQtyByCompany(order.getCompanyId(), itemIds);
    Map<Long, BigDecimal> committed =
        lineMapper.sumOpenDemandExcluding(order.getCompanyId(), orderId).stream()
            .collect(Collectors.toMap(SalesOpenDemandRow::itemId, SalesOpenDemandRow::remainingQty));
    Map<Long, ItemBrief> items =
        masterDataQueryFacade.findItems(itemIds).stream()
            .collect(Collectors.toMap(ItemBrief::id, Function.identity()));
    boolean sufficient = true;
    List<SalesOrderAtpView.Item> rows = new java.util.ArrayList<>();
    for (Map.Entry<Long, BigDecimal> entry : required.entrySet()) {
      long itemId = entry.getKey();
      BigDecimal requiredQty = entry.getValue();
      BigDecimal supply =
          onHand.getOrDefault(itemId, BigDecimal.ZERO)
              .add(inTransit.getOrDefault(itemId, BigDecimal.ZERO));
      BigDecimal demand = committed.getOrDefault(itemId, BigDecimal.ZERO);
      BigDecimal available = supply.subtract(demand).max(BigDecimal.ZERO);
      BigDecimal shortage = requiredQty.subtract(available).max(BigDecimal.ZERO);
      if (shortage.signum() > 0) {
        sufficient = false;
      }
      ItemBrief item = items.get(itemId);
      rows.add(
          new SalesOrderAtpView.Item(
              itemId,
              item == null ? null : item.code(),
              item == null ? null : item.name(),
              requiredQty,
              available,
              shortage));
    }
    return new SalesOrderAtpView(orderId, sufficient, rows);
  }
}
