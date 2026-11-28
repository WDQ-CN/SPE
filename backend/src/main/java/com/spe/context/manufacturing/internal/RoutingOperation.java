package com.spe.context.manufacturing.internal;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.math.BigDecimal;
import lombok.Data;

/** 工艺路线工序（V1039）。 */
@Data
@TableName("routing_operation")
public class RoutingOperation {

  @TableId(type = IdType.AUTO)
  private Long id;

  private Long routingId;
  private Integer opNo;
  private String name;
  private Long workCenterId;
  private BigDecimal setupMinutes;
  private BigDecimal runMinutesPerUnit;
}
