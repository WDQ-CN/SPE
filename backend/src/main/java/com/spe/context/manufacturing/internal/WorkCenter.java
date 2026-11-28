package com.spe.context.manufacturing.internal;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import lombok.Data;

/** 工作中心（V1039）。 */
@Data
@TableName("work_center")
public class WorkCenter {

  @TableId(type = IdType.AUTO)
  private Long id;

  private Long companyId;
  private Long plantId;
  private String code;
  private String name;
  private BigDecimal capacityPerDay;
  private BigDecimal hourlyRate;
  private WorkCenterStatus status;
  private Integer version;
  private LocalDateTime createdAt;
  private LocalDateTime updatedAt;
}
