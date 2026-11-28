package com.spe.context.quality.internal;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** 质量文件详情投影。 */
public record QualityDocumentView(
    long id,
    String docNo,
    QualityDocumentType docType,
    long companyId,
    String companyName,
    long itemId,
    String itemCode,
    String itemName,
    String lotNo,
    Long supplierId,
    Long customerId,
    String referenceType,
    Long referenceId,
    String issuedTo,
    LocalDate issueDate,
    QualityDocumentStatus status,
    String remarks,
    LocalDateTime createdAt,
    List<Line> lines) {

  public record Line(String name, String spec, String result, String unit) {}
}
