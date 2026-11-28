package com.spe.context.quality.internal;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import lombok.Data;

/** 召回客户通知（docs/erp/37 §4.5）。 */
@Data
@TableName("quality_recall_notice")
public class QualityRecallNotice {

  @TableId(type = IdType.AUTO)
  private Long id;

  private Long recallId;
  private Long customerId;
  private String customerCode;
  private String customerName;
  private String channel;
  private String status;
  private Integer shipmentCount;
  private BigDecimal shippedQty;
  private String message;
  private Long createdBy;
  private LocalDateTime createdAt;
  private LocalDateTime sentAt;
  private LocalDateTime acknowledgedAt;
}
