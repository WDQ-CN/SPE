package com.spe.context.manufacturing.internal;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import lombok.Data;

/** 工序报工记录（V1039，不可删除）。 */
@Data
@TableName("operation_report")
public class OperationReport {

  @TableId(type = IdType.AUTO)
  private Long id;

  private Long workOrderOperationId;
  private BigDecimal qtyGood;
  private BigDecimal qtyScrap;
  private BigDecimal minutes;
  private Long reportedBy;
  private LocalDateTime createdAt;
}
