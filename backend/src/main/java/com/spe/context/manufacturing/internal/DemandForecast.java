package com.spe.context.manufacturing.internal;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import lombok.Data;

/** 需求预测（V1050）。 */
@Data
@TableName("demand_forecast")
public class DemandForecast {

  @TableId(type = IdType.AUTO)
  private Long id;

  private Long companyId;
  private Long itemId;
  private String period;
  private BigDecimal qty;
  private Integer version;
  private Long createdBy;
  private Long updatedBy;
  private LocalDateTime createdAt;
  private LocalDateTime updatedAt;
}
