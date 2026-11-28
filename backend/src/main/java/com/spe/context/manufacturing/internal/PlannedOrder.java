package com.spe.context.manufacturing.internal;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import lombok.Data;

/** MRP 计划订单（V1036）：按物料汇总的净需求。 */
@Data
@TableName("planned_order")
public class PlannedOrder {

  @TableId(type = IdType.AUTO)
  private Long id;

  private Long runId;
  private Long companyId;
  private Long plantId;
  private Long itemId;
  private PlannedOrderType orderType;
  private BigDecimal qty;
  private String uom;
  private Integer levelNo;
  private BigDecimal grossQty;
  private BigDecimal onHandQty;
  private BigDecimal scheduledQty;
  private PlannedOrderStatus status;
  private Long workOrderId;
  private LocalDateTime firmedAt;
  private LocalDateTime canceledAt;
  private LocalDateTime createdAt;
}
