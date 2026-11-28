package com.spe.context.quality.internal;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** 供应商审核详情投影。 */
public record SupplierAuditView(
    long id,
    String auditNo,
    long companyId,
    String companyName,
    long supplierId,
    String supplierName,
    SupplierAuditType auditType,
    LocalDate plannedDate,
    Long leadAuditor,
    String scope,
    SupplierAuditStatus status,
    String summary,
    LocalDateTime createdAt,
    LocalDateTime startedAt,
    LocalDateTime completedAt,
    List<Finding> findings) {

  public record Finding(
      long id,
      String findingNo,
      AuditFindingSeverity severity,
      String description,
      String correctiveAction,
      LocalDate dueDate,
      AuditFindingStatus status,
      Long closedBy,
      LocalDateTime closedAt,
      LocalDateTime createdAt) {}
}
