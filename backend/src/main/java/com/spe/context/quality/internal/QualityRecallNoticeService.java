package com.spe.context.quality.internal;

import com.spe.common.web.BizException;
import com.spe.common.web.ErrorCode;
import com.spe.context.masterdata.api.ItemBrief;
import com.spe.context.masterdata.api.MasterDataQueryFacade;
import com.spe.context.sales.api.SalesLotTraceFacade;
import com.spe.context.sales.api.SalesLotTraceFacade.ShippedLotCustomer;
import com.spe.context.system.api.AuditAction;
import com.spe.context.system.api.AuditFacade;
import com.spe.context.system.api.AuditTargetType;
import com.spe.context.system.api.DataScopeFacade;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 召回客户影响面与通知状态机（docs/erp/37 §4.5、QMS-015）。 */
@Service
@RequiredArgsConstructor
public class QualityRecallNoticeService {

  private static final int MESSAGE_MAX = 500;

  private final QualityRecallMapper recallMapper;
  private final QualityRecallNoticeMapper noticeMapper;
  private final SalesLotTraceFacade salesLotTraceFacade;
  private final MasterDataQueryFacade masterDataQueryFacade;
  private final AuditFacade auditFacade;
  private final DataScopeFacade dataScopeFacade;

  @Transactional(readOnly = true)
  public List<QualityRecallNoticeView> list(long recallId, long operatorId) {
    QualityRecall recall = requireRecall(recallId);
    ensureCompany(recall.getCompanyId(), operatorId);
    return noticeMapper.findByRecall(recallId).stream()
        .map(QualityRecallNoticeService::view)
        .toList();
  }

  /** 幂等生成：按批次反查已发货客户，重复调用只刷新影响面，不重置通知状态。 */
  @Transactional
  public List<QualityRecallNoticeView> generate(long recallId, long operatorId) {
    QualityRecall recall =
        recallMapper
            .lockById(recallId)
            .orElseThrow(() -> new BizException(ErrorCode.QUALITY_RECALL_NOT_FOUND));
    if (recall.getStatus() != QualityRecallStatus.OPEN) {
      throw new BizException(
          ErrorCode.QUALITY_RECALL_NOTICE_INVALID, "仅进行中的召回可生成客户通知");
    }
    ensureCompany(recall.getCompanyId(), operatorId);
    ItemBrief item = masterDataQueryFacade.findItem(recall.getItemId()).orElse(null);
    List<ShippedLotCustomer> customers =
        salesLotTraceFacade.findShippedCustomers(
            recall.getCompanyId(), recall.getItemId(), recall.getLotNo());
    int removedPending = 0;
    List<Long> activeCustomerIds =
        customers.stream().map(ShippedLotCustomer::customerId).toList();
    for (QualityRecallNotice existing : noticeMapper.findByRecall(recallId)) {
      if ("PENDING".equals(existing.getStatus())
          && !activeCustomerIds.contains(existing.getCustomerId())) {
        noticeMapper.deleteById(existing.getId());
        removedPending++;
      }
    }
    String message = message(recall, item);
    for (ShippedLotCustomer customer : customers) {
      QualityRecallNotice notice = new QualityRecallNotice();
      notice.setRecallId(recallId);
      notice.setCustomerId(customer.customerId());
      notice.setCustomerCode(customer.customerCode());
      notice.setCustomerName(customer.customerName());
      notice.setShipmentCount(customer.shipmentCount());
      notice.setShippedQty(customer.shippedQty());
      notice.setMessage(message);
      notice.setCreatedBy(operatorId);
      noticeMapper.upsert(notice);
    }
    auditFacade.record(
        AuditAction.QUALITY_RECALL_NOTICE_GENERATE,
        AuditTargetType.QUALITY_RECALL,
        recallId,
        Map.of(
            "recallNo", recall.getRecallNo(),
            "customers", customers.size(),
            "removedPending", removedPending));
    return noticeMapper.findByRecall(recallId).stream()
        .map(QualityRecallNoticeService::view)
        .toList();
  }

  @Transactional
  public QualityRecallNoticeView markSent(long recallId, long noticeId, long operatorId) {
    QualityRecall recall = requireOpenRecall(recallId);
    ensureCompany(recall.getCompanyId(), operatorId);
    requireNotice(recallId, noticeId);
    if (noticeMapper.markSent(recallId, noticeId, LocalDateTime.now(ZoneOffset.UTC)) == 0) {
      throw new BizException(
          ErrorCode.QUALITY_RECALL_NOTICE_STATUS_INVALID, "仅待发送的通知可标记发送");
    }
    auditFacade.record(
        AuditAction.QUALITY_RECALL_NOTICE_SEND,
        AuditTargetType.QUALITY_RECALL,
        recallId,
        Map.of("noticeId", noticeId));
    return view(requireNotice(recallId, noticeId));
  }

  @Transactional
  public QualityRecallNoticeView acknowledge(long recallId, long noticeId, long operatorId) {
    QualityRecall recall = requireOpenRecall(recallId);
    ensureCompany(recall.getCompanyId(), operatorId);
    requireNotice(recallId, noticeId);
    if (noticeMapper.markAcknowledged(recallId, noticeId, LocalDateTime.now(ZoneOffset.UTC))
        == 0) {
      throw new BizException(
          ErrorCode.QUALITY_RECALL_NOTICE_STATUS_INVALID, "仅已发送的通知可登记回执");
    }
    auditFacade.record(
        AuditAction.QUALITY_RECALL_NOTICE_ACK,
        AuditTargetType.QUALITY_RECALL,
        recallId,
        Map.of("noticeId", noticeId));
    return view(requireNotice(recallId, noticeId));
  }

  private QualityRecall requireRecall(long recallId) {
    return recallMapper
        .findById(recallId)
        .orElseThrow(() -> new BizException(ErrorCode.QUALITY_RECALL_NOT_FOUND));
  }

  /** 通知发送/回执与召回关闭/取消串行：已不在 OPEN 的召回不允许继续推进通知。 */
  private QualityRecall requireOpenRecall(long recallId) {
    QualityRecall recall =
        recallMapper
            .lockById(recallId)
            .orElseThrow(() -> new BizException(ErrorCode.QUALITY_RECALL_NOT_FOUND));
    if (recall.getStatus() != QualityRecallStatus.OPEN) {
      throw new BizException(
          ErrorCode.QUALITY_RECALL_NOTICE_INVALID, "仅进行中的召回可操作客户通知");
    }
    return recall;
  }

  private void ensureCompany(long companyId, long operatorId) {
    if (!dataScopeFacade.scopeOf(operatorId).allowsCompany(companyId)) {
      throw new BizException(ErrorCode.DATA_SCOPE_DENIED);
    }
  }

  private QualityRecallNotice requireNotice(long recallId, long noticeId) {
    return noticeMapper
        .findByRecallAndId(recallId, noticeId)
        .orElseThrow(() -> new BizException(ErrorCode.QUALITY_RECALL_NOTICE_NOT_FOUND));
  }

  private static String message(QualityRecall recall, ItemBrief item) {
    String itemText = item == null ? "#" + recall.getItemId() : item.code() + " " + item.name();
    String text =
        "召回 "
            + recall.getRecallNo()
            + "：物料 "
            + itemText
            + "，批次 "
            + recall.getLotNo()
            + "，原因："
            + recall.getReason()
            + "。请立即停止使用并配合处置。";
    return text.length() <= MESSAGE_MAX ? text : text.substring(0, MESSAGE_MAX);
  }

  private static QualityRecallNoticeView view(QualityRecallNotice notice) {
    return new QualityRecallNoticeView(
        notice.getId(),
        notice.getRecallId(),
        notice.getCustomerId(),
        notice.getCustomerCode(),
        notice.getCustomerName(),
        notice.getChannel(),
        notice.getStatus(),
        notice.getShipmentCount() == null ? 0 : notice.getShipmentCount(),
        notice.getShippedQty(),
        notice.getMessage(),
        notice.getCreatedAt(),
        notice.getSentAt(),
        notice.getAcknowledgedAt());
  }
}
