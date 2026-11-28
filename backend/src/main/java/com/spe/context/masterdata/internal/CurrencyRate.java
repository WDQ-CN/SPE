package com.spe.context.masterdata.internal;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.spe.context.masterdata.api.CurrencyRateType;
import com.spe.context.masterdata.api.MasterDataStatus;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.Data;

/** 汇率主数据（docs/erp/31 §4）：1 单位外币 = rate 单位公司本位币。 */
@Data
@TableName("currency_rate")
public class CurrencyRate {

  @TableId(type = IdType.AUTO)
  private Long id;

  private Long companyId;
  private String currency;
  private CurrencyRateType rateType;
  private BigDecimal rate;
  private LocalDate validFrom;
  private String source;
  private MasterDataStatus status;
  private Integer version;
  private Long createdBy;
  private LocalDateTime createdAt;
}
