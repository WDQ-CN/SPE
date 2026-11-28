package com.spe.context.procurement.api;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 已付款申请的银行对账投影（FIN-016）。 */
public record PaidPaymentBrief(
    long id, String docNo, long companyId, BigDecimal amount, String currency, LocalDateTime paidAt) {}
