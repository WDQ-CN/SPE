package com.spe.context.finance.internal;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import lombok.Data;

/** 预算占用：一条来源单据一行，取消时释放（V1063）。 */
@Data
@TableName("budget_commitment")
public class BudgetCommitment {

  @TableId(type = IdType.AUTO)
  private Long id;

  private Long budgetId;
  private String sourceType;
  private Long sourceId;
  private BigDecimal amount;
  private BudgetCommitmentStatus status;
  private LocalDateTime createdAt;
  private LocalDateTime releasedAt;
}
