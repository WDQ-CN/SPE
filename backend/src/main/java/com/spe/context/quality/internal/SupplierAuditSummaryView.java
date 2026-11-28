package com.spe.context.quality.internal;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 供应商审核列表投影。 */
public record SupplierAuditSummaryView(
    long id,
    String auditNo,
    long companyId,
    long supplierId,
    String supplierName,
    SupplierAuditType auditType,
    LocalDate plannedDate,
    Long leadAuditor,
    SupplierAuditStatus status,
    int findingCount,
    int openFindingCount,
    LocalDateTime createdAt,
    LocalDateTime completedAt) {}
