package com.spe.context.sales.api;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 已收款记录的银行对账投影（FIN-016）。 */
public record PaidReceiptBrief(
    long id, String receiptNo, long companyId, BigDecimal amount, String currency,
    LocalDateTime receivedAt) {}
