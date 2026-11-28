package com.spe.context.project.internal;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import lombok.Data;

/** 项目完工百分比收入确认记录（V1066）。 */
@Data
@TableName("project_revenue_recognition")
public class ProjectRevenueRecognition {

  @TableId(type = IdType.AUTO)
  private Long id;

  private Long projectId;
  private String method;
  private BigDecimal percentage;
  private BigDecimal costBasis;
  private BigDecimal revenueAmount;
  private BigDecimal cumulativeRevenue;
  private Long recognizedBy;
  private LocalDateTime recognizedAt;
  private LocalDateTime createdAt;
}
