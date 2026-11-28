package com.spe.context.finance.internal;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.Data;

/** 银行对账单（V1068；FIN-016）。 */
@Data
@TableName("bank_statement")
public class BankStatement {

  @TableId(type = IdType.AUTO)
  private Long id;

  private String statementNo;
  private Long companyId;
  private String accountName;
  private String currency;
  private LocalDate periodStart;
  private LocalDate periodEnd;
  private BigDecimal openingBalance;
  private BigDecimal closingBalance;
  private BankStatementStatus status;
  private Long createdBy;
  private LocalDateTime createdAt;
  private LocalDateTime closedAt;
  private Integer version;
}
