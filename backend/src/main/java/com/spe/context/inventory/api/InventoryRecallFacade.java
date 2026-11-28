package com.spe.context.inventory.api;

import java.math.BigDecimal;

/**
 * 质量召回库存门面：按物料+批次冻结剩余可用库存，取消召回时释放。
 *
 * <p>来源类型固定为 {@code QUALITY_RECALL}，唯一键保证同一召回不重复冻结同一库位。
 */
public interface InventoryRecallFacade {

  /** 冻结该批次全部可用库存，返回实际冻结数量；批次不存在/无库存时返回 0。 */
  BigDecimal freezeLot(long companyId, long itemId, String lotNo, long recallId);

  /** 释放某召回的冻结（取消召回）。 */
  void releaseRecall(long recallId);
}
