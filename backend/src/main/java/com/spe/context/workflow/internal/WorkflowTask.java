package com.spe.context.workflow.internal;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Data;

/** 工作流任务。 */
@Data
@TableName("workflow_task")
public class WorkflowTask {

  @TableId(type = IdType.AUTO)
  private Long id;

  private Long instanceId;
  private Integer seqNo;
  private String approverRole;
  private WorkflowTaskStatus status;
  private LocalDateTime assignedAt;
  private LocalDateTime dueAt;
  private LocalDateTime escalatedAt;
  private String escalationRole;
  private Long assignedUserId;
  private Long transferredBy;
  private LocalDateTime transferredAt;
  private String transferReason;
  private Long actedBy;
  private LocalDateTime actedAt;
  private String opinion;

  /** 待办查询联表带出的实例公司，仅用于委托范围过滤，不落库。 */
  @TableField(exist = false)
  private Long instanceCompanyId;
}
