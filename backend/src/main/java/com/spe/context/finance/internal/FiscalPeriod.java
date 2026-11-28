package com.spe.context.finance.internal;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Data;

/** 会计期间（V1038；docs/erp/34 §5.5）。 */
@Data
@TableName("finance_fiscal_period")
public class FiscalPeriod {

  @TableId(type = IdType.AUTO)
  private Long id;

  private Long companyId;
  private Integer fiscalYear;
  private Integer period;
  private FiscalPeriodStatus status;
  private Long closedBy;
  private LocalDateTime closedAt;
  private Long reopenedBy;
  private LocalDateTime reopenedAt;
  private Integer version;
  private LocalDateTime createdAt;
  private LocalDateTime updatedAt;
}
