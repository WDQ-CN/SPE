package com.spe.context.quality.internal;

import com.spe.common.page.PageQuery;
import com.spe.common.page.PageResult;
import com.spe.common.web.BizException;
import com.spe.common.web.ErrorCode;
import com.spe.context.inventory.api.InventoryRecallFacade;
import com.spe.context.masterdata.api.CompanyBrief;
import com.spe.context.masterdata.api.ItemBrief;
import com.spe.context.masterdata.api.MasterDataQueryFacade;
import com.spe.context.supplier.api.SupplierQueryFacade;
import com.spe.context.system.api.AuditAction;
import com.spe.context.system.api.AuditFacade;
import com.spe.context.system.api.AuditTargetType;
import com.spe.context.system.api.DataScope;
import com.spe.context.system.api.DataScopeFacade;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 质量召回：批次冻结、关闭与取消（docs/erp/37 §4.5、QMS-015）。 */
@Service
@RequiredArgsConstructor
public class QualityRecallService {

  private final QualityRecallMapper recallMapper;
  private final MasterDataQueryFacade masterDataQueryFacade;
  private final SupplierQueryFacade supplierQueryFacade;
  private final InventoryRecallFacade inventoryRecallFacade;
  private final AuditFacade auditFacade;
  private final DataScopeFacade dataScopeFacade;

  @Transactional
  public QualityRecallView create(
      long operatorId,
      long companyId,
      long itemId,
      String lotNo,
      Long supplierId,
      String reason) {
    ensureCompany(companyId, operatorId);
    masterDataQueryFacade
        .findCompany(companyId)
        .filter(CompanyBrief::active)
        .orElseThrow(() -> new BizException(ErrorCode.COMPANY_NOT_FOUND));
    masterDataQueryFacade
        .findItem(itemId)
        .filter(ItemBrief::active)
        .orElseThrow(() -> new BizException(ErrorCode.ITEM_NOT_FOUND));
    if (lotNo == null || lotNo.isBlank()) {
      throw new BizException(ErrorCode.QUALITY_RECALL_INVALID, "召回批次不能为空");
    }
    if (reason == null || reason.isBlank()) {
      throw new BizException(ErrorCode.QUALITY_RECALL_INVALID, "召回原因不能为空");
    }
    if (supplierId != null) {
      supplierQueryFacade
          .findById(supplierId)
          .orElseThrow(() -> new BizException(ErrorCode.QUALITY_RECALL_INVALID, "供应商不存在"));
    }
    if (recallMapper.countOpenByLot(companyId, itemId, lotNo.trim()) > 0) {
      throw new BizException(
          ErrorCode.QUALITY_RECALL_INVALID, "该批次已有进行中的召回，请先关闭或取消");
    }
    QualityRecall recall = new QualityRecall();
    recall.setRecallNo(QualitySupport.docNo("RCL"));
    recall.setCompanyId(companyId);
    recall.setItemId(itemId);
    recall.setLotNo(lotNo.trim());
    recall.setSupplierId(supplierId);
    recall.setReason(reason.trim());
    recall.setHeldQty(BigDecimal.ZERO);
    recall.setStatus(QualityRecallStatus.OPEN);
    recall.setCreatedBy(operatorId);
    recallMapper.insert(recall);
    BigDecimal held =
        inventoryRecallFacade.freezeLot(companyId, itemId, recall.getLotNo(), recall.getId());
    recall.setHeldQty(held);
    recallMapper.updateById(recall);
    auditFacade.record(
        AuditAction.QUALITY_RECALL_CREATE,
        AuditTargetType.QUALITY_RECALL,
        recall.getId(),
        Map.of(
            "recallNo", recall.getRecallNo(),
            "itemId", itemId,
            "lotNo", recall.getLotNo(),
            "heldQty", held));
    return view(recall.getId());
  }

  @Transactional(readOnly = true)
  public PageResult<QualityRecallView> page(
      int page, int size, Long companyId, String status, long operatorId) {
    DataScope scope = dataScopeFacade.scopeOf(operatorId);
    if (!scope.isAll() && companyId != null && !scope.allowsCompany(companyId)) {
      throw new BizException(ErrorCode.DATA_SCOPE_DENIED);
    }
    Long effectiveCompany = scope.enforceCompany(companyId);
    PageQuery query = PageQuery.of(page, size);
    QualityRecallStatus parsed = status == null || status.isBlank() ? null : parseStatus(status);
    List<QualityRecall> rows =
        recallMapper.findPage(effectiveCompany, parsed, query.offset(), query.size());
    Map<Long, ItemBrief> items =
        rows.isEmpty()
            ? Map.of()
            : masterDataQueryFacade
                .findItems(rows.stream().map(QualityRecall::getItemId).distinct().toList())
                .stream()
                .collect(Collectors.toMap(ItemBrief::id, Function.identity()));
    return PageResult.of(
        rows.stream().map(row -> viewOf(row, items.get(row.getItemId()))).toList(),
        recallMapper.countBy(effectiveCompany, parsed),
        query.page(),
        query.size());
  }

  @Transactional
  public QualityRecallView close(long id, String disposition, long operatorId) {
    QualityRecall recall = lock(id);
    ensureCompany(recall.getCompanyId(), operatorId);
    if (disposition == null || disposition.isBlank()) {
      throw new BizException(ErrorCode.QUALITY_RECALL_INVALID, "召回处置结论不能为空");
    }
    if (recallMapper.markClosed(id, disposition.trim(), LocalDateTime.now(ZoneOffset.UTC)) == 0) {
      throw new BizException(ErrorCode.QUALITY_RECALL_STATUS_INVALID);
    }
    auditFacade.record(
        AuditAction.QUALITY_RECALL_CLOSE,
        AuditTargetType.QUALITY_RECALL,
        id,
        Map.of("recallNo", recall.getRecallNo()));
    return view(id);
  }

  @Transactional
  public QualityRecallView cancel(long id, String reason, long operatorId) {
    QualityRecall recall = lock(id);
    ensureCompany(recall.getCompanyId(), operatorId);
    String canceledReason = reason == null || reason.isBlank() ? "召回取消" : reason.trim();
    if (recallMapper.markCanceled(id, canceledReason, LocalDateTime.now(ZoneOffset.UTC)) == 0) {
      throw new BizException(ErrorCode.QUALITY_RECALL_STATUS_INVALID);
    }
    inventoryRecallFacade.releaseRecall(id);
    auditFacade.record(
        AuditAction.QUALITY_RECALL_CANCEL,
        AuditTargetType.QUALITY_RECALL,
        id,
        Map.of("recallNo", recall.getRecallNo(), "reason", canceledReason));
    return view(id);
  }

  private QualityRecall lock(long id) {
    return recallMapper
        .lockById(id)
        .orElseThrow(() -> new BizException(ErrorCode.QUALITY_RECALL_NOT_FOUND));
  }

  private void ensureCompany(long companyId, long operatorId) {
    if (!dataScopeFacade.scopeOf(operatorId).allowsCompany(companyId)) {
      throw new BizException(ErrorCode.DATA_SCOPE_DENIED);
    }
  }

  private QualityRecallView view(long id) {
    QualityRecall recall =
        recallMapper
            .findById(id)
            .orElseThrow(() -> new BizException(ErrorCode.QUALITY_RECALL_NOT_FOUND));
    ItemBrief item = masterDataQueryFacade.findItem(recall.getItemId()).orElse(null);
    return viewOf(recall, item);
  }

  private static QualityRecallView viewOf(QualityRecall recall, ItemBrief item) {
    return new QualityRecallView(
        recall.getId(),
        recall.getRecallNo(),
        recall.getCompanyId(),
        recall.getItemId(),
        item == null ? null : item.code(),
        item == null ? null : item.name(),
        recall.getLotNo(),
        recall.getSupplierId(),
        recall.getReason(),
        recall.getHeldQty(),
        recall.getStatus(),
        recall.getDisposition(),
        recall.getCreatedAt(),
        recall.getClosedAt());
  }

  private static QualityRecallStatus parseStatus(String status) {
    try {
      return QualityRecallStatus.valueOf(status.trim().toUpperCase());
    } catch (RuntimeException ex) {
      throw new BizException(ErrorCode.BAD_REQUEST, "召回状态不合法");
    }
  }
}
