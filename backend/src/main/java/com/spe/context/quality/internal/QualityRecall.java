package com.spe.context.quality.internal;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import lombok.Data;

/** 质量召回（V1051）。 */
@Data
@TableName("quality_recall")
public class QualityRecall {

  @TableId(type = IdType.AUTO)
  private Long id;

  private String recallNo;
  private Long companyId;
  private Long itemId;
  private String lotNo;
  private Long supplierId;
  private String reason;
  private BigDecimal heldQty;
  private QualityRecallStatus status;
  private String disposition;
  private Long createdBy;
  private LocalDateTime createdAt;
  private LocalDateTime closedAt;
}
