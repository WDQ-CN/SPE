package com.spe.context.inventory.internal;

import com.spe.context.inventory.api.InventoryRecallFacade;
import java.math.BigDecimal;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 质量召回库存实现：按批次冻结全部可用量。 */
@Service
@RequiredArgsConstructor
public class InventoryRecallFacadeImpl implements InventoryRecallFacade {

  private static final String SOURCE_TYPE = "QUALITY_RECALL";

  private final InventoryLotMapper lotMapper;
  private final InventoryStockMapper stockMapper;
  private final InventoryAllocationService allocationService;

  @Override
  @Transactional
  public BigDecimal freezeLot(long companyId, long itemId, String lotNo, long recallId) {
    if (lotNo == null || lotNo.isBlank()) {
      return BigDecimal.ZERO;
    }
    InventoryLot lot =
        lotMapper.findByItemAndLotNo(itemId, lotNo.trim()).orElse(null);
    if (lot == null) {
      // 批次号不存在时不得回退到 lot_id=0，否则会冻结同物料的非批次库存。
      return BigDecimal.ZERO;
    }
    long lotId = lot.getId();
    BigDecimal held = BigDecimal.ZERO;
    for (InventoryStock row : stockMapper.findByItemAndLot(companyId, itemId, lotId)) {
      BigDecimal available = row.availableQty();
      if (available.signum() <= 0) {
        continue;
      }
      allocationService.freeze(
          companyId,
          row.getWarehouseId(),
          row.getLocationId(),
          itemId,
          lotId,
          null,
          available,
          "质量召回",
          SOURCE_TYPE,
          recallId);
      held = held.add(available);
    }
    return held;
  }

  @Override
  @Transactional
  public void releaseRecall(long recallId) {
    allocationService.releaseFreezesBySource(SOURCE_TYPE, recallId);
  }
}
