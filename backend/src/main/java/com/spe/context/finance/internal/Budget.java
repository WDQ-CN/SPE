package com.spe.context.finance.internal;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import lombok.Data;

/** 预算（V1063；docs/erp/32 P2P-014、34 FIN-013）。 */
@Data
@TableName("budget")
public class Budget {

  @TableId(type = IdType.AUTO)
  private Long id;

  private Long companyId;
  /** 0 = 公司级；工厂级优先。 */
  private Long plantId;

  private Integer fiscalYear;
  private Integer fiscalMonth;
  private BigDecimal budgetAmount;
  private BigDecimal committedAmount;
  private BigDecimal actualAmount;
  private BudgetStatus status;
  private Integer version;
  private Long createdBy;
  private LocalDateTime createdAt;
  private LocalDateTime updatedAt;
}
