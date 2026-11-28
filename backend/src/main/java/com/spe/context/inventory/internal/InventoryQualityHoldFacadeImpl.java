package com.spe.context.inventory.internal;

import com.spe.common.web.BizException;
import com.spe.common.web.ErrorCode;
import com.spe.context.inventory.api.InventoryQualityHoldFacade;
import java.math.BigDecimal;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 质量隔离冻结实现：按收货行冻结批次库存，检验完成后按检验单释放。 */
@Service
@RequiredArgsConstructor
public class InventoryQualityHoldFacadeImpl implements InventoryQualityHoldFacade {

  private static final String SOURCE_TYPE = "QUALITY_INSPECTION";

  private final InventoryLotMapper lotMapper;
  private final InventoryAllocationService allocationService;

  @Override
  @Transactional
  public void holdReceivedLine(
      long companyId,
      long warehouseId,
      Long locationId,
      long itemId,
      String lotNo,
      BigDecimal qty,
      long inspectionId,
      String reason) {
    long lotId;
    if (lotNo == null || lotNo.isBlank()) {
      lotId = 0L;
    } else {
      // 批次号非空却查不到批次时不得回退到 lot_id=0，否则会冻结同物料的非批次库存。
      lotId =
          lotMapper
              .findByItemAndLotNo(itemId, lotNo.trim())
              .map(InventoryLot::getId)
              .orElseThrow(() -> new BizException(ErrorCode.INVENTORY_LOT_NOT_FOUND));
    }
    allocationService.freeze(
        companyId,
        warehouseId,
        locationId,
        itemId,
        lotId,
        null,
        qty,
        reason,
        SOURCE_TYPE,
        inspectionId);
  }

  @Override
  @Transactional
  public void releaseInspectionHold(long inspectionId) {
    allocationService.releaseFreezesBySource(SOURCE_TYPE, inspectionId);
  }
}
