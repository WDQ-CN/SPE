package com.spe.context.quality.internal;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.Data;

/** 供应商审核发现项。 */
@Data
@TableName("supplier_audit_finding")
public class SupplierAuditFinding {

  @TableId(type = IdType.AUTO)
  private Long id;

  private Long auditId;
  private String findingNo;
  private AuditFindingSeverity severity;
  private String description;
  private String correctiveAction;
  private LocalDate dueDate;
  private AuditFindingStatus status;
  private Long closedBy;
  private LocalDateTime closedAt;
  private Long createdBy;
  private LocalDateTime createdAt;
}
