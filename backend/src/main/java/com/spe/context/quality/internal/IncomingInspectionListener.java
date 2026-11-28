package com.spe.context.quality.internal;

import com.spe.context.inventory.api.InventoryQualityHoldFacade;
import com.spe.context.procurement.api.events.GoodsReceiptReversedEvent;
import com.spe.context.procurement.api.events.GoodsReceivedEvent;
import com.spe.context.procurement.api.events.GoodsReceivedLine;
import com.spe.context.system.api.AuditAction;
import com.spe.context.system.api.AuditFacade;
import com.spe.context.system.api.AuditTargetType;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * 收货自动 IQC（docs/erp/37，QMS-002/003）。
 *
 * <p>排在库存收货监听之后：库存先落余额与批次，再按批次冻结为待检；检验不合格沿用既有 NCR。
 * 事件与收货同事务，冻结失败会回滚整张收货单，避免“已收货但未隔离”的窗口。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class IncomingInspectionListener {

  private static final String SOURCE_GOODS_RECEIPT = "GOODS_RECEIPT";

  private final InspectionPlanMapper planMapper;
  private final InspectionService inspectionService;
  private final InspectionOrderMapper orderMapper;
  private final InventoryQualityHoldFacade qualityHoldFacade;
  private final AuditFacade auditFacade;

  @EventListener
  @Order(10)
  @Transactional
  public void onGoodsReceived(GoodsReceivedEvent event) {
    int created = 0;
    for (GoodsReceivedLine line : event.lines()) {
      if (orderMapper.countBySourceLine(
              SOURCE_GOODS_RECEIPT, event.goodsReceiptId(), line.goodsReceiptLineId())
          > 0) {
        continue;
      }
      InspectionPlan plan =
          planMapper
              .findActiveIqc(event.companyId(), line.itemId(), event.supplierId())
              .orElse(null);
      if (plan == null) {
        continue;
      }
      InspectionOrderView inspection =
          inspectionService.createOrderInternal(
              0L,
              event.companyId(),
              plan.getId(),
              SOURCE_GOODS_RECEIPT,
              event.goodsReceiptId(),
              line.goodsReceiptLineId(),
              line.itemId(),
              event.supplierId(),
              line.lotNo(),
              line.qty());
      qualityHoldFacade.holdReceivedLine(
          event.companyId(),
          event.warehouseId(),
          line.locationId(),
          line.itemId(),
          line.lotNo(),
          line.qty(),
          inspection.id(),
          "收货待检（IQC）");
      created++;
    }
    if (created > 0) {
      log.info(
          "收货 {} 自动创建 {} 张 IQC 检验单并冻结待检库存", event.goodsReceiptId(), created);
    }
  }

  @EventListener
  @Order(Ordered.HIGHEST_PRECEDENCE)
  @Transactional
  public void onGoodsReceiptReversed(GoodsReceiptReversedEvent event) {
    for (InspectionOrder inspection :
        orderMapper.findBySource(SOURCE_GOODS_RECEIPT, event.goodsReceiptId())) {
      qualityHoldFacade.releaseInspectionHold(inspection.getId());
      if (orderMapper.cancelPending(inspection.getId(), LocalDateTime.now(ZoneOffset.UTC)) > 0) {
        auditFacade.record(
            AuditAction.INSPECTION_ORDER_CANCEL,
            AuditTargetType.INSPECTION_ORDER,
            inspection.getId(),
            Map.of(
                "orderNo", inspection.getOrderNo(),
                "goodsReceiptId", event.goodsReceiptId(),
                "reason", "收货冲销"));
      }
    }
  }
}
