package com.spe.context.finance.internal;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.Data;

/** 银行对账单行（V1068）。 */
@Data
@TableName("bank_statement_line")
public class BankStatementLine {

  @TableId(type = IdType.AUTO)
  private Long id;

  private Long statementId;
  private Integer lineNo;
  private LocalDate txnDate;
  private BankLineDirection direction;
  private BigDecimal amount;
  private String reference;
  private String counterparty;
  private BankLineMatchType matchedType;
  private Long matchedId;
  private BankLineStatus status;
  private Long matchedBy;
  private LocalDateTime matchedAt;
  private LocalDateTime createdAt;
}
