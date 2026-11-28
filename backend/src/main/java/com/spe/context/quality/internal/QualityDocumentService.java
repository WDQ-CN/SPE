package com.spe.context.quality.internal;

import com.spe.common.page.PageQuery;
import com.spe.common.page.PageResult;
import com.spe.common.web.BizException;
import com.spe.common.web.ErrorCode;
import com.spe.context.masterdata.api.CompanyBrief;
import com.spe.context.masterdata.api.ItemBrief;
import com.spe.context.masterdata.api.MasterDataQueryFacade;
import com.spe.context.system.api.AuditAction;
import com.spe.context.system.api.AuditFacade;
import com.spe.context.system.api.AuditTargetType;
import com.spe.context.system.api.DataScope;
import com.spe.context.system.api.DataScopeFacade;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.util.HtmlUtils;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/** CoA/CoC 质量文件（docs/erp/37，QMS-010）。 */
@Service
@RequiredArgsConstructor
public class QualityDocumentService {

  private final QualityDocumentMapper documentMapper;
  private final MasterDataQueryFacade masterDataQueryFacade;
  private final ObjectMapper objectMapper;
  private final AuditFacade auditFacade;
  private final DataScopeFacade dataScopeFacade;

  @Transactional
  public QualityDocumentView create(
      long operatorId,
      long companyId,
      String docType,
      long itemId,
      String lotNo,
      Long supplierId,
      Long customerId,
      String referenceType,
      Long referenceId,
      String issuedTo,
      LocalDate issueDate,
      String remarks,
      List<QualityDocumentView.Line> lines) {
    ensureCompany(companyId, operatorId);
    masterDataQueryFacade
        .findCompany(companyId)
        .filter(CompanyBrief::active)
        .orElseThrow(() -> new BizException(ErrorCode.COMPANY_NOT_FOUND));
    ItemBrief item =
        masterDataQueryFacade
            .findItem(itemId)
            .filter(ItemBrief::active)
            .orElseThrow(() -> new BizException(ErrorCode.ITEM_NOT_FOUND));
    QualityDocumentType type = parseType(docType);
    String normalizedLot = lotNo == null ? null : lotNo.trim();
    if (normalizedLot == null || normalizedLot.isEmpty()) {
      throw new BizException(ErrorCode.QUALITY_DOCUMENT_INVALID, "批次号不能为空");
    }
    if (lines == null || lines.isEmpty()) {
      throw new BizException(ErrorCode.QUALITY_DOCUMENT_INVALID, "质量文件至少需要一个检验项目");
    }
    for (QualityDocumentView.Line line : lines) {
      if (line.name() == null
          || line.name().isBlank()
          || line.result() == null
          || line.result().isBlank()) {
        throw new BizException(ErrorCode.QUALITY_DOCUMENT_INVALID, "检验项目名称与结果不能为空");
      }
    }
    QualityDocument document = new QualityDocument();
    document.setDocNo(QualitySupport.docNo(type.name()));
    document.setDocType(type);
    document.setCompanyId(companyId);
    document.setItemId(itemId);
    document.setLotNo(normalizedLot);
    document.setSupplierId(supplierId);
    document.setCustomerId(customerId);
    document.setReferenceType(referenceType == null ? null : referenceType.trim());
    document.setReferenceId(referenceId);
    document.setIssuedTo(issuedTo == null ? null : issuedTo.trim());
    document.setIssueDate(issueDate == null ? LocalDate.now() : issueDate);
    document.setStatus(QualityDocumentStatus.ISSUED);
    try {
      document.setContentJson(objectMapper.writeValueAsString(lines));
    } catch (Exception ex) {
      throw new BizException(ErrorCode.QUALITY_DOCUMENT_INVALID, "检验项目序列化失败");
    }
    document.setRemarks(remarks == null ? null : remarks.trim());
    document.setCreatedBy(operatorId);
    documentMapper.insert(document);
    auditFacade.record(
        AuditAction.QUALITY_DOCUMENT_CREATE,
        AuditTargetType.QUALITY_DOCUMENT,
        document.getId(),
        Map.of(
            "docNo", document.getDocNo(),
            "docType", type.name(),
            "itemId", itemId,
            "lotNo", normalizedLot));
    return detail(document.getId(), operatorId);
  }

  @Transactional(readOnly = true)
  public PageResult<QualityDocumentSummaryView> page(
      int page, int size, Long companyId, String type, String status, long operatorId) {
    DataScope scope = dataScopeFacade.scopeOf(operatorId);
    if (!scope.isAll() && companyId != null && !scope.allowsCompany(companyId)) {
      throw new BizException(ErrorCode.DATA_SCOPE_DENIED);
    }
    Long effectiveCompany = scope.enforceCompany(companyId);
    PageQuery query = PageQuery.of(page, size);
    QualityDocumentType parsedType =
        type == null || type.isBlank() ? null : parseType(type);
    QualityDocumentStatus parsedStatus =
        status == null || status.isBlank() ? null : parseStatus(status);
    List<QualityDocument> rows =
        documentMapper.findPage(
            effectiveCompany, parsedType, parsedStatus, query.offset(), query.size());
    Map<Long, ItemBrief> items = itemsOf(rows);
    return PageResult.of(
        rows.stream().map(row -> summary(row, items.get(row.getItemId()))).toList(),
        documentMapper.countBy(effectiveCompany, parsedType, parsedStatus),
        query.page(),
        query.size());
  }

  @Transactional(readOnly = true)
  public QualityDocumentView detail(long id, long operatorId) {
    QualityDocument document =
        documentMapper
            .findById(id)
            .orElseThrow(() -> new BizException(ErrorCode.QUALITY_DOCUMENT_NOT_FOUND));
    ensureCompany(document.getCompanyId(), operatorId);
    ItemBrief item = masterDataQueryFacade.findItem(document.getItemId()).orElse(null);
    CompanyBrief company = masterDataQueryFacade.findCompany(document.getCompanyId()).orElse(null);
    return new QualityDocumentView(
        document.getId(),
        document.getDocNo(),
        document.getDocType(),
        document.getCompanyId(),
        company == null ? null : company.name(),
        document.getItemId(),
        item == null ? null : item.code(),
        item == null ? null : item.name(),
        document.getLotNo(),
        document.getSupplierId(),
        document.getCustomerId(),
        document.getReferenceType(),
        document.getReferenceId(),
        document.getIssuedTo(),
        document.getIssueDate(),
        document.getStatus(),
        document.getRemarks(),
        document.getCreatedAt(),
        parseLines(document));
  }

  @Transactional
  public QualityDocumentView cancel(long id, long operatorId) {
    QualityDocument document =
        documentMapper
            .lockById(id)
            .orElseThrow(() -> new BizException(ErrorCode.QUALITY_DOCUMENT_NOT_FOUND));
    ensureCompany(document.getCompanyId(), operatorId);
    if (documentMapper.markCanceled(id) == 0) {
      throw new BizException(ErrorCode.QUALITY_DOCUMENT_STATUS_INVALID);
    }
    auditFacade.record(
        AuditAction.QUALITY_DOCUMENT_CANCEL,
        AuditTargetType.QUALITY_DOCUMENT,
        id,
        Map.of("operatorId", operatorId));
    return detail(id, operatorId);
  }

  @Transactional(readOnly = true)
  public Html html(long id, long operatorId) {
    QualityDocumentView detail = detail(id, operatorId);
    StringBuilder html = new StringBuilder();
    html.append("<!doctype html><html><head><meta charset=\"utf-8\"><title>")
        .append(escape(detail.docNo()))
        .append("</title><style>body{font-family:sans-serif;margin:32px;color:#222}"
            + "h1{font-size:20px}table{width:100%;border-collapse:collapse;margin-top:16px}"
            + "th,td{border:1px solid #999;padding:6px 8px;font-size:13px;text-align:left}"
            + "th{background:#f2f2f2}.meta{margin-top:8px;font-size:13px;line-height:1.8}</style>"
            + "</head><body><h1>")
        .append(detail.docType() == QualityDocumentType.COA ? "Certificate of Analysis" : "Certificate of Conformance")
        .append("</h1><div class=\"meta\">")
        .append("文件编号：").append(escape(detail.docNo())).append("<br>")
        .append("公司：").append(escape(detail.companyName())).append("<br>")
        .append("物料：").append(escape(detail.itemCode())).append(" · ")
        .append(escape(detail.itemName())).append("<br>")
        .append("批次：").append(escape(detail.lotNo())).append("<br>")
        .append("签发日期：").append(escape(String.valueOf(detail.issueDate()))).append("<br>")
        .append("发给：").append(escape(detail.issuedTo())).append("<br>")
        .append("状态：").append(escape(detail.status().name()))
        .append("</div><table><thead><tr><th>检验项目</th><th>规格</th><th>结果</th><th>单位</th></tr></thead><tbody>");
    for (QualityDocumentView.Line line : detail.lines()) {
      html.append("<tr><td>").append(escape(line.name())).append("</td><td>")
          .append(escape(line.spec())).append("</td><td>")
          .append(escape(line.result())).append("</td><td>")
          .append(escape(line.unit())).append("</td></tr>");
    }
    html.append("</tbody></table>");
    if (detail.remarks() != null) {
      html.append("<p>备注：").append(escape(detail.remarks())).append("</p>");
    }
    html.append("</body></html>");
    return new Html(detail.docNo() + ".html", html.toString());
  }

  private List<QualityDocumentView.Line> parseLines(QualityDocument document) {
    try {
      return document.getContentJson() == null
          ? List.of()
          : objectMapper.readValue(
              document.getContentJson(), new TypeReference<List<QualityDocumentView.Line>>() {});
    } catch (Exception ex) {
      throw new BizException(ErrorCode.QUALITY_DOCUMENT_INVALID, "质量文件内容解析失败");
    }
  }

  private void ensureCompany(long companyId, long operatorId) {
    if (!dataScopeFacade.scopeOf(operatorId).allowsCompany(companyId)) {
      throw new BizException(ErrorCode.DATA_SCOPE_DENIED);
    }
  }

  private Map<Long, ItemBrief> itemsOf(List<QualityDocument> rows) {
    List<Long> ids = rows.stream().map(QualityDocument::getItemId).distinct().toList();
    if (ids.isEmpty()) {
      return Map.of();
    }
    return masterDataQueryFacade.findItems(ids).stream()
        .collect(Collectors.toMap(ItemBrief::id, Function.identity()));
  }

  private static QualityDocumentSummaryView summary(QualityDocument document, ItemBrief item) {
    return new QualityDocumentSummaryView(
        document.getId(),
        document.getDocNo(),
        document.getDocType(),
        document.getCompanyId(),
        document.getItemId(),
        item == null ? null : item.code(),
        item == null ? null : item.name(),
        document.getLotNo(),
        document.getIssuedTo(),
        document.getIssueDate(),
        document.getStatus(),
        document.getCreatedAt());
  }

  private static QualityDocumentType parseType(String type) {
    try {
      return QualityDocumentType.valueOf(type.trim().toUpperCase());
    } catch (RuntimeException ex) {
      throw new BizException(ErrorCode.QUALITY_DOCUMENT_INVALID, "质量文件类型必须为 COA/COC");
    }
  }

  private static QualityDocumentStatus parseStatus(String status) {
    try {
      return QualityDocumentStatus.valueOf(status.trim().toUpperCase());
    } catch (RuntimeException ex) {
      throw new BizException(ErrorCode.BAD_REQUEST, "质量文件状态不合法");
    }
  }

  private static String escape(String value) {
    return value == null ? "—" : HtmlUtils.htmlEscape(value);
  }

  /** HTML 下载结果。 */
  public record Html(String filename, String content) {}
}
