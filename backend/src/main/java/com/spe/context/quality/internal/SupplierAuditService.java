package com.spe.context.quality.internal;

import com.spe.common.page.PageQuery;
import com.spe.common.page.PageResult;
import com.spe.common.web.BizException;
import com.spe.common.web.ErrorCode;
import com.spe.context.masterdata.api.CompanyBrief;
import com.spe.context.masterdata.api.MasterDataQueryFacade;
import com.spe.context.supplier.api.SupplierBrief;
import com.spe.context.supplier.api.SupplierQueryFacade;
import com.spe.context.system.api.AuditAction;
import com.spe.context.system.api.AuditFacade;
import com.spe.context.system.api.AuditTargetType;
import com.spe.context.system.api.DataScope;
import com.spe.context.system.api.DataScopeFacade;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 供应商审核计划/发现项/复审闭环（docs/erp/37，QMS-009）。 */
@Service
@RequiredArgsConstructor
public class SupplierAuditService {

  private final SupplierAuditMapper auditMapper;
  private final SupplierAuditFindingMapper findingMapper;
  private final MasterDataQueryFacade masterDataQueryFacade;
  private final SupplierQueryFacade supplierQueryFacade;
  private final AuditFacade auditFacade;
  private final DataScopeFacade dataScopeFacade;

  @Transactional
  public SupplierAuditView create(
      long operatorId,
      long companyId,
      long supplierId,
      String auditType,
      LocalDate plannedDate,
      Long leadAuditor,
      String scope) {
    ensureCompany(companyId, operatorId);
    masterDataQueryFacade
        .findCompany(companyId)
        .filter(CompanyBrief::active)
        .orElseThrow(() -> new BizException(ErrorCode.COMPANY_NOT_FOUND));
    supplierQueryFacade
        .findById(supplierId)
        .filter(SupplierBrief::enabled)
        .orElseThrow(() -> new BizException(ErrorCode.BAD_REQUEST, "供应商不存在或已停用"));
    if (plannedDate == null) {
      throw new BizException(ErrorCode.BAD_REQUEST, "计划日期不能为空");
    }
    SupplierAudit audit = new SupplierAudit();
    audit.setAuditNo(QualitySupport.docNo("AUD"));
    audit.setCompanyId(companyId);
    audit.setSupplierId(supplierId);
    audit.setAuditType(parseType(auditType));
    audit.setPlannedDate(plannedDate);
    audit.setLeadAuditor(leadAuditor);
    audit.setScope(trimToNull(scope));
    audit.setStatus(SupplierAuditStatus.PLANNED);
    audit.setCreatedBy(operatorId);
    auditMapper.insert(audit);
    auditFacade.record(
        AuditAction.SUPPLIER_AUDIT_CREATE,
        AuditTargetType.SUPPLIER_AUDIT,
        audit.getId(),
        Map.of(
            "auditNo", audit.getAuditNo(),
            "supplierId", supplierId,
            "auditType", audit.getAuditType().name()));
    return detail(audit.getId(), operatorId);
  }

  @Transactional(readOnly = true)
  public PageResult<SupplierAuditSummaryView> page(
      int page, int size, Long companyId, Long supplierId, String status, long operatorId) {
    DataScope scope = dataScopeFacade.scopeOf(operatorId);
    if (!scope.isAll() && companyId != null && !scope.allowsCompany(companyId)) {
      throw new BizException(ErrorCode.DATA_SCOPE_DENIED);
    }
    Long effectiveCompany = scope.enforceCompany(companyId);
    PageQuery query = PageQuery.of(page, size);
    SupplierAuditStatus parsedStatus =
        status == null || status.isBlank() ? null : parseStatus(status);
    List<SupplierAudit> rows =
        auditMapper.findPage(
            effectiveCompany, supplierId, parsedStatus, query.offset(), query.size());
    Map<Long, String> supplierNames =
        supplierQueryFacade
            .findByIds(rows.stream().map(SupplierAudit::getSupplierId).distinct().toList())
            .stream()
            .collect(Collectors.toMap(SupplierBrief::id, SupplierBrief::name));
    Map<Long, SupplierAuditFindingMapper.AuditFindingStat> stats =
        rows.isEmpty()
            ? Map.of()
            : findingMapper
                .statsByAuditIds(rows.stream().map(SupplierAudit::getId).toList())
                .stream()
                .collect(
                    Collectors.toMap(
                        SupplierAuditFindingMapper.AuditFindingStat::auditId,
                        Function.identity()));
    return PageResult.of(
        rows.stream()
            .map(
                row -> {
                  SupplierAuditFindingMapper.AuditFindingStat stat = stats.get(row.getId());
                  return new SupplierAuditSummaryView(
                      row.getId(),
                      row.getAuditNo(),
                      row.getCompanyId(),
                      row.getSupplierId(),
                      supplierNames.getOrDefault(row.getSupplierId(), "#" + row.getSupplierId()),
                      row.getAuditType(),
                      row.getPlannedDate(),
                      row.getLeadAuditor(),
                      row.getStatus(),
                      stat == null ? 0 : stat.total(),
                      stat == null ? 0 : stat.openCount(),
                      row.getCreatedAt(),
                      row.getCompletedAt());
                })
            .toList(),
        auditMapper.countBy(effectiveCompany, supplierId, parsedStatus),
        query.page(),
        query.size());
  }

  @Transactional(readOnly = true)
  public SupplierAuditView detail(long id, long operatorId) {
    SupplierAudit audit =
        auditMapper
            .findById(id)
            .orElseThrow(() -> new BizException(ErrorCode.SUPPLIER_AUDIT_NOT_FOUND));
    ensureCompany(audit.getCompanyId(), operatorId);
    String companyName =
        masterDataQueryFacade.findCompany(audit.getCompanyId()).map(CompanyBrief::name).orElse(null);
    String supplierName =
        supplierQueryFacade
            .findById(audit.getSupplierId())
            .map(SupplierBrief::name)
            .orElse("#" + audit.getSupplierId());
    List<SupplierAuditView.Finding> findings =
        findingMapper.findByAuditId(id).stream()
            .map(
                finding ->
                    new SupplierAuditView.Finding(
                        finding.getId(),
                        finding.getFindingNo(),
                        finding.getSeverity(),
                        finding.getDescription(),
                        finding.getCorrectiveAction(),
                        finding.getDueDate(),
                        finding.getStatus(),
                        finding.getClosedBy(),
                        finding.getClosedAt(),
                        finding.getCreatedAt()))
            .toList();
    return new SupplierAuditView(
        audit.getId(),
        audit.getAuditNo(),
        audit.getCompanyId(),
        companyName,
        audit.getSupplierId(),
        supplierName,
        audit.getAuditType(),
        audit.getPlannedDate(),
        audit.getLeadAuditor(),
        audit.getScope(),
        audit.getStatus(),
        audit.getSummary(),
        audit.getCreatedAt(),
        audit.getStartedAt(),
        audit.getCompletedAt(),
        findings);
  }

  @Transactional
  public SupplierAuditView start(long id, long operatorId) {
    SupplierAudit audit = lock(id);
    ensureCompany(audit.getCompanyId(), operatorId);
    if (auditMapper.markStarted(id, LocalDateTime.now(ZoneOffset.UTC)) == 0) {
      throw new BizException(ErrorCode.SUPPLIER_AUDIT_STATUS_INVALID);
    }
    auditFacade.record(
        AuditAction.SUPPLIER_AUDIT_START,
        AuditTargetType.SUPPLIER_AUDIT,
        id,
        Map.of("auditNo", audit.getAuditNo()));
    return detail(id, operatorId);
  }

  @Transactional
  public SupplierAuditView addFinding(
      long operatorId,
      long id,
      String severity,
      String description,
      String correctiveAction,
      LocalDate dueDate) {
    SupplierAudit audit = lock(id);
    ensureCompany(audit.getCompanyId(), operatorId);
    if (audit.getStatus() != SupplierAuditStatus.IN_PROGRESS) {
      throw new BizException(ErrorCode.SUPPLIER_AUDIT_STATUS_INVALID, "审核未开始，不能登记发现项");
    }
    if (description == null || description.isBlank()) {
      throw new BizException(ErrorCode.BAD_REQUEST, "发现描述不能为空");
    }
    SupplierAuditFinding finding = new SupplierAuditFinding();
    finding.setAuditId(id);
    finding.setFindingNo(QualitySupport.docNo("FND"));
    finding.setSeverity(parseSeverity(severity));
    finding.setDescription(description.trim());
    finding.setCorrectiveAction(trimToNull(correctiveAction));
    finding.setDueDate(dueDate);
    finding.setStatus(AuditFindingStatus.OPEN);
    finding.setCreatedBy(operatorId);
    findingMapper.insert(finding);
    auditFacade.record(
        AuditAction.SUPPLIER_AUDIT_FINDING_ADD,
        AuditTargetType.SUPPLIER_AUDIT_FINDING,
        finding.getId(),
        Map.of(
            "findingNo", finding.getFindingNo(),
            "auditId", id,
            "severity", finding.getSeverity().name()));
    return detail(id, operatorId);
  }

  @Transactional
  public SupplierAuditView closeFinding(long auditId, long findingId, long operatorId) {
    SupplierAudit audit = lock(auditId);
    ensureCompany(audit.getCompanyId(), operatorId);
    if (audit.getStatus() != SupplierAuditStatus.IN_PROGRESS) {
      throw new BizException(ErrorCode.SUPPLIER_AUDIT_STATUS_INVALID, "审核不在进行中");
    }
    SupplierAuditFinding finding =
        findingMapper
            .lockById(findingId)
            .orElseThrow(() -> new BizException(ErrorCode.AUDIT_FINDING_NOT_FOUND));
    if (!finding.getAuditId().equals(auditId)) {
      throw new BizException(ErrorCode.AUDIT_FINDING_NOT_FOUND);
    }
    if (findingMapper.close(findingId, operatorId, LocalDateTime.now(ZoneOffset.UTC)) == 0) {
      throw new BizException(ErrorCode.AUDIT_FINDING_STATUS_INVALID);
    }
    auditFacade.record(
        AuditAction.SUPPLIER_AUDIT_FINDING_CLOSE,
        AuditTargetType.SUPPLIER_AUDIT_FINDING,
        findingId,
        Map.of("findingNo", finding.getFindingNo(), "auditId", auditId));
    return detail(auditId, operatorId);
  }

  @Transactional
  public SupplierAuditView complete(long id, String summary, long operatorId) {
    SupplierAudit audit = lock(id);
    ensureCompany(audit.getCompanyId(), operatorId);
    if (audit.getStatus() != SupplierAuditStatus.IN_PROGRESS) {
      throw new BizException(ErrorCode.SUPPLIER_AUDIT_STATUS_INVALID);
    }
    if (findingMapper.countOpen(id) > 0) {
      throw new BizException(ErrorCode.SUPPLIER_AUDIT_FINDINGS_OPEN);
    }
    if (auditMapper.markCompleted(id, trimToNull(summary), LocalDateTime.now(ZoneOffset.UTC)) == 0) {
      throw new BizException(ErrorCode.SUPPLIER_AUDIT_STATUS_INVALID);
    }
    auditFacade.record(
        AuditAction.SUPPLIER_AUDIT_COMPLETE,
        AuditTargetType.SUPPLIER_AUDIT,
        id,
        Map.of("auditNo", audit.getAuditNo()));
    return detail(id, operatorId);
  }

  @Transactional
  public SupplierAuditView cancel(long id, long operatorId) {
    SupplierAudit audit = lock(id);
    ensureCompany(audit.getCompanyId(), operatorId);
    if (auditMapper.markCanceled(id, LocalDateTime.now(ZoneOffset.UTC)) == 0) {
      throw new BizException(ErrorCode.SUPPLIER_AUDIT_STATUS_INVALID, "只有已计划审核可以取消");
    }
    auditFacade.record(
        AuditAction.SUPPLIER_AUDIT_CANCEL,
        AuditTargetType.SUPPLIER_AUDIT,
        id,
        Map.of("auditNo", audit.getAuditNo()));
    return detail(id, operatorId);
  }

  private void ensureCompany(long companyId, long operatorId) {
    if (!dataScopeFacade.scopeOf(operatorId).allowsCompany(companyId)) {
      throw new BizException(ErrorCode.DATA_SCOPE_DENIED);
    }
  }

  private SupplierAudit lock(long id) {
    return auditMapper
        .lockById(id)
        .orElseThrow(() -> new BizException(ErrorCode.SUPPLIER_AUDIT_NOT_FOUND));
  }

  private static SupplierAuditType parseType(String type) {
    try {
      return SupplierAuditType.valueOf(type.trim().toUpperCase());
    } catch (RuntimeException ex) {
      throw new BizException(ErrorCode.BAD_REQUEST, "审核类型必须为 ON_SITE/DOCUMENT/REMOTE");
    }
  }

  private static SupplierAuditStatus parseStatus(String status) {
    try {
      return SupplierAuditStatus.valueOf(status.trim().toUpperCase());
    } catch (RuntimeException ex) {
      throw new BizException(ErrorCode.BAD_REQUEST, "审核状态不合法");
    }
  }

  private static AuditFindingSeverity parseSeverity(String severity) {
    try {
      return AuditFindingSeverity.valueOf(severity.trim().toUpperCase());
    } catch (RuntimeException ex) {
      throw new BizException(ErrorCode.BAD_REQUEST, "严重度必须为 MAJOR/MINOR/OBSERVATION");
    }
  }

  private static String trimToNull(String value) {
    return value == null || value.isBlank() ? null : value.trim();
  }
}
