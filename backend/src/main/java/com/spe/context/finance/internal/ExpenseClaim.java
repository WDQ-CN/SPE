package com.spe.context.finance.internal;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.Data;

/** 费用报销（V1065；docs/erp/34 FIN-013）。 */
@Data
@TableName("expense_claim")
public class ExpenseClaim {

  @TableId(type = IdType.AUTO)
  private Long id;

  private String claimNo;
  private Long companyId;
  private Long plantId;
  private Long claimantId;
  private ExpenseCategory category;
  private BigDecimal amount;
  private String currency;
  private LocalDate expenseDate;
  private String description;
  private ExpenseClaimStatus status;
  private LocalDateTime submittedAt;
  private Long approvedBy;
  private LocalDateTime approvedAt;
  private String rejectReason;
  private Integer version;
  private LocalDateTime createdAt;
  private LocalDateTime updatedAt;
}
