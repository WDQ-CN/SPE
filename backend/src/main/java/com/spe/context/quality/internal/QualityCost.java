package com.spe.context.quality.internal;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.Data;

/** 质量成本。 */
@Data
@TableName("quality_cost")
public class QualityCost {

  @TableId(type = IdType.AUTO)
  private Long id;

  private String costNo;
  private Long companyId;
  private QualityCostType costType;
  private BigDecimal amount;
  private String currency;
  private LocalDate costDate;
  private Long supplierId;
  private Long itemId;
  private String lotNo;
  private String sourceType;
  private Long sourceId;
  private String description;
  private Long createdBy;
  private LocalDateTime createdAt;
}
