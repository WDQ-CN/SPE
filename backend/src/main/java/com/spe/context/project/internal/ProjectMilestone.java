package com.spe.context.project.internal;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import lombok.Data;

/** 项目收入里程碑（V1041）。 */
@Data
@TableName("project_milestone")
public class ProjectMilestone {

  @TableId(type = IdType.AUTO)
  private Long id;

  private Long projectId;
  private Integer seqNo;
  private String name;
  private BigDecimal amount;
  private MilestoneStatus status;
  private LocalDateTime recognizedAt;
  private Long recognizedBy;
  private LocalDateTime createdAt;
}
