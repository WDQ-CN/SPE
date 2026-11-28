package com.spe.context.quality.internal;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.Data;

/** CoA/CoC 质量文件（V1044）。 */
@Data
@TableName("quality_document")
public class QualityDocument {

  @TableId(type = IdType.AUTO)
  private Long id;

  private String docNo;
  private QualityDocumentType docType;
  private Long companyId;
  private Long itemId;
  private String lotNo;
  private Long supplierId;
  private Long customerId;
  private String referenceType;
  private Long referenceId;
  private String issuedTo;
  private LocalDate issueDate;
  private QualityDocumentStatus status;
  private String contentJson;
  private String remarks;
  private Long createdBy;
  private LocalDateTime createdAt;
}
