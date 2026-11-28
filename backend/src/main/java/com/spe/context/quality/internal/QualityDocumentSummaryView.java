package com.spe.context.quality.internal;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 质量文件列表投影。 */
public record QualityDocumentSummaryView(
    long id,
    String docNo,
    QualityDocumentType docType,
    long companyId,
    long itemId,
    String itemCode,
    String itemName,
    String lotNo,
    String issuedTo,
    LocalDate issueDate,
    QualityDocumentStatus status,
    LocalDateTime createdAt) {}
