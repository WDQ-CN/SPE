package com.spe.context.manufacturing.internal;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import lombok.Data;

/** 工单工序（V1039）：工单下达时从生效工艺冻结。 */
@Data
@TableName("work_order_operation")
public class WorkOrderOperation {

  @TableId(type = IdType.AUTO)
  private Long id;

  private Long workOrderId;
  private Integer opNo;
  private String name;
  private Long workCenterId;
  private OperationStatus status;
  private BigDecimal plannedQty;
  private BigDecimal completedQty;
  private BigDecimal scrapQty;
  private BigDecimal setupMinutes;
  private BigDecimal runMinutesPerUnit;
  private LocalDateTime startedAt;
  private LocalDateTime completedAt;
}
