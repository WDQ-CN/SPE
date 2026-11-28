package com.spe.context.reporting.internal;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Data;

/** 报表周期调度（V1049）。 */
@Data
@TableName("report_schedule")
public class ReportSchedule {

  @TableId(type = IdType.AUTO)
  private Long id;

  private Long companyId;
  private Long definitionId;
  private String cronExpression;
  private Integer asOfOffsetDays;
  private Boolean enabled;
  private LocalDateTime lastRunAt;
  private LocalDateTime nextRunAt;
  private Long createdBy;
  private LocalDateTime createdAt;
  private Integer version;
}
