package com.spe.context.quality.internal;

import com.spe.common.page.PageQuery;
import com.spe.common.page.PageResult;
import com.spe.common.web.BizException;
import com.spe.common.web.ErrorCode;
import com.spe.context.notify.api.NotifyFacade;
import com.spe.context.supplier.api.SupplierQueryFacade;
import com.spe.context.system.api.AuditAction;
import com.spe.context.system.api.AuditFacade;
import com.spe.context.system.api.AuditTargetType;
import com.spe.context.system.api.DataScope;
import com.spe.context.system.api.DataScopeFacade;
import com.spe.context.system.api.Role;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 供应商证书（docs/erp/37 §4.4）：有效期状态实时计算。 */
@Service
@RequiredArgsConstructor
public class SupplierCertificateService {

  private final SupplierCertificateMapper certificateMapper;
  private final SupplierCertificateAlertMapper alertMapper;
  private final SupplierQueryFacade supplierQueryFacade;
  private final NotifyFacade notifyFacade;
  private final AuditFacade auditFacade;
  private final DataScopeFacade dataScopeFacade;

  @Transactional
  public SupplierCertificateView create(
      long operatorId,
      long companyId,
      long supplierId,
      Long itemId,
      String certType,
      String certNo,
      LocalDate validFrom,
      LocalDate validTo) {
    ensureCompany(companyId, operatorId);
    supplierQueryFacade
        .findById(supplierId)
        .filter(com.spe.context.supplier.api.SupplierBrief::enabled)
        .orElseThrow(() -> new BizException(ErrorCode.SUPPLIER_NOT_FOUND));
    if (certType == null || certType.isBlank()
        || certNo == null || certNo.isBlank()
        || validFrom == null
        || validTo == null
        || validTo.isBefore(validFrom)) {
      throw new BizException(ErrorCode.SUPPLIER_CERTIFICATE_INVALID);
    }
    SupplierCertificate certificate = new SupplierCertificate();
    certificate.setCompanyId(companyId);
    certificate.setSupplierId(supplierId);
    certificate.setItemId(itemId);
    certificate.setCertType(certType.trim().toUpperCase());
    certificate.setCertNo(certNo.trim());
    certificate.setValidFrom(validFrom);
    certificate.setValidTo(validTo);
    certificate.setStatus(CertificateStatus.VALID);
    certificate.setCreatedBy(operatorId);
    try {
      certificateMapper.insert(certificate);
    } catch (DuplicateKeyException ex) {
      throw new BizException(ErrorCode.SUPPLIER_CERTIFICATE_INVALID, "证书编号已存在");
    }
    auditFacade.record(
        AuditAction.SUPPLIER_CERTIFICATE_CREATE,
        AuditTargetType.SUPPLIER_CERTIFICATE,
        certificate.getId(),
        Map.of("supplierId", supplierId, "certNo", certificate.getCertNo(), "type", certType));
    return view(certificate);
  }

  @Transactional(readOnly = true)
  public PageResult<SupplierCertificateView> page(
      int page, int size, Long companyId, Long supplierId, long operatorId) {
    DataScope scope = dataScopeFacade.scopeOf(operatorId);
    if (!scope.isAll() && companyId != null && !scope.allowsCompany(companyId)) {
      throw new BizException(ErrorCode.DATA_SCOPE_DENIED);
    }
    Long effectiveCompany = scope.enforceCompany(companyId);
    PageQuery query = PageQuery.of(page, size);
    List<SupplierCertificateView> rows =
        certificateMapper.findPage(effectiveCompany, supplierId, query.offset(), query.size())
            .stream()
            .map(SupplierCertificateService::view)
            .toList();
    return PageResult.of(
        rows,
        certificateMapper.countBy(effectiveCompany, supplierId),
        query.page(),
        query.size());
  }

  @Transactional(readOnly = true)
  public List<SupplierCertificateView> expiring(long companyId, int days, long operatorId) {
    ensureCompany(companyId, operatorId);
    if (days < 1 || days > 365) {
      throw new BizException(ErrorCode.BAD_REQUEST, "预警天数必须在 1~365 之间");
    }
    return certificateMapper
        .findExpiring(companyId, LocalDate.now(ZoneOffset.UTC).plusDays(days))
        .stream()
        .map(SupplierCertificateService::view)
        .toList();
  }

  /**
   * 全公司扫描即将到期/已过期的有效证书：每张证书同一扫描日只生成一条去重记录，并按公司新增数量给
   * ADMIN/MANAGER 写一条摘要通知；不输出供应商/证书明细，收件人按公司数据范围收敛。
   */
  @Transactional
  public int scanExpiry(int days) {
    if (days < 1 || days > 365) {
      throw new BizException(ErrorCode.BAD_REQUEST, "预警天数必须在 1~365 之间");
    }
    LocalDate today = LocalDate.now(ZoneOffset.UTC);
    List<SupplierCertificate> expiring =
        certificateMapper.findExpiringAll(today.plusDays(days));
    int alerts = 0;
    Map<Long, Integer> alertsByCompany = new LinkedHashMap<>();
    for (SupplierCertificate certificate : expiring) {
      if (alertMapper.insertIfAbsent(certificate.getId(), today, days) == 0) {
        continue;
      }
      long remaining = ChronoUnit.DAYS.between(today, certificate.getValidTo());
      auditFacade.record(
          AuditAction.SUPPLIER_CERTIFICATE_EXPIRY_ALERT,
          AuditTargetType.SUPPLIER_CERTIFICATE,
          certificate.getId(),
          Map.of(
              "certType", certificate.getCertType(),
              "daysBefore", days,
              "remainingDays", remaining));
      alertsByCompany.merge(certificate.getCompanyId(), 1, Integer::sum);
      alerts++;
    }
    alertsByCompany.forEach(
        (companyId, count) ->
            notifyFacade.sendToRoles(
                Set.of(Role.ADMIN, Role.MANAGER),
                companyId,
                NotifyFacade.TYPE_SUPPLIER_CERTIFICATE_EXPIRING,
                "供应商证书到期预警",
                "本次扫描新增 " + count + " 张供应商证书将在 " + days + " 天内到期或已过期，请进入质量管理页处理"));
    return alerts;
  }

  /** 吊销为终态；已吊销证书不再计入 PO 门禁的有效证书数。 */
  @Transactional
  public SupplierCertificateView revoke(long id, String reason, long operatorId) {
    SupplierCertificate certificate =
        certificateMapper
            .findById(id)
            .orElseThrow(() -> new BizException(ErrorCode.SUPPLIER_CERTIFICATE_NOT_FOUND));
    ensureCompany(certificate.getCompanyId(), operatorId);
    if (certificate.getStatus() != CertificateStatus.VALID) {
      throw new BizException(ErrorCode.SUPPLIER_CERTIFICATE_STATUS_INVALID, "证书已吊销");
    }
    String normalized = reason == null ? "" : reason.trim();
    if (normalized.isEmpty() || normalized.length() > 200) {
      throw new BizException(
          ErrorCode.SUPPLIER_CERTIFICATE_REVOKE_INVALID, "吊销原因必填且不超过 200 字");
    }
    if (certificateMapper.revoke(id, LocalDateTime.now(ZoneOffset.UTC), operatorId, normalized) == 0) {
      throw new BizException(ErrorCode.SUPPLIER_CERTIFICATE_STATUS_INVALID);
    }
    auditFacade.record(
        AuditAction.SUPPLIER_CERTIFICATE_REVOKE,
        AuditTargetType.SUPPLIER_CERTIFICATE,
        id,
        Map.of(
            "supplierId", certificate.getSupplierId(),
            "certNo", certificate.getCertNo(),
            "reason", normalized));
    return view(certificateMapper.findById(id).orElseThrow());
  }

  private void ensureCompany(long companyId, long operatorId) {
    if (!dataScopeFacade.scopeOf(operatorId).allowsCompany(companyId)) {
      throw new BizException(ErrorCode.DATA_SCOPE_DENIED);
    }
  }

  private static SupplierCertificateView view(SupplierCertificate certificate) {
    LocalDate today = LocalDate.now(ZoneOffset.UTC);
    long days = ChronoUnit.DAYS.between(today, certificate.getValidTo());
    String effective =
        certificate.getStatus() == CertificateStatus.REVOKED
            ? "REVOKED"
            : days < 0 ? "EXPIRED" : days <= 30 ? "EXPIRING" : "VALID";
    return new SupplierCertificateView(
        certificate.getId(),
        certificate.getCompanyId(),
        certificate.getSupplierId(),
        certificate.getItemId(),
        certificate.getCertType(),
        certificate.getCertNo(),
        certificate.getValidFrom(),
        certificate.getValidTo(),
        certificate.getStatus(),
        effective,
        days,
        certificate.getRevokedAt(),
        certificate.getRevokeReason());
  }
}
