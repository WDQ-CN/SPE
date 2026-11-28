package com.spe.context.inventory.api;

import java.math.BigDecimal;

/**
 * 质量隔离（IQC 待检）库存冻结入口。
 *
 * <p>收货自动检验由 quality 监听收货事件触发；库存侧只负责按来源单据冻结/释放，
 * 不反查检验计划，避免 inventory → quality 的反向依赖。
 */
public interface InventoryQualityHoldFacade {

  /** 冻结一笔刚收货的库存；lotNo 为空时按非批次库存（lotId=0）处理。 */
  void holdReceivedLine(
      long companyId,
      long warehouseId,
      Long locationId,
      long itemId,
      String lotNo,
      BigDecimal qty,
      long inspectionId,
      String reason);

  /** 释放某张检验单关联的全部有效冻结；无冻结时静默返回（检验可手工创建）。 */
  void releaseInspectionHold(long inspectionId);
}
