package com.spe.context.workflow.internal;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Data;

/** 审批委托：委托人在时间窗/公司内把角色审批权授予代理人（docs/erp/39 BI-006）。 */
@Data
@TableName("workflow_delegation")
public class WorkflowDelegation {

  @TableId(type = IdType.AUTO)
  private Long id;

  private Long companyId;
  private Long fromUserId;
  private Long toUserId;
  private LocalDateTime startAt;
  private LocalDateTime endAt;
  private String reason;
  private String status;
  private Long createdBy;
  private LocalDateTime createdAt;
  private Long revokedBy;
  private LocalDateTime revokedAt;
}
