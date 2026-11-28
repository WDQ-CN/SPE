package com.spe.context.quality.internal;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.Data;

/** 供应商审核。 */
@Data
@TableName("supplier_audit")
public class SupplierAudit {

  @TableId(type = IdType.AUTO)
  private Long id;

  private String auditNo;
  private Long companyId;
  private Long supplierId;
  private SupplierAuditType auditType;
  private LocalDate plannedDate;
  private Long leadAuditor;
  private String scope;
  private SupplierAuditStatus status;
  private String summary;
  private Long createdBy;
  private LocalDateTime createdAt;
  private LocalDateTime startedAt;
  private LocalDateTime completedAt;
}
