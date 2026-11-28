package com.spe.context.workflow.internal;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Data;

/** 审批加签：主任务通过前必须全部签署完成。 */
@Data
@TableName("workflow_task_signature")
public class WorkflowTaskSignature {

  @TableId(type = IdType.AUTO)
  private Long id;

  private Long taskId;
  private Long userId;
  private String status;
  private String reason;
  private Long createdBy;
  private LocalDateTime createdAt;
  private LocalDateTime actedAt;
  private String opinion;
}
