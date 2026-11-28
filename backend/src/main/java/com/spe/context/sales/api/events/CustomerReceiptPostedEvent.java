package com.spe.context.sales.api.events;

import com.spe.common.event.DomainEvent;
import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 客户收款已过账：财务生成银行/AR/汇兑损益。
 *
 * <p>`baseAmount` 是按发票汇率折算的 AR 冲减额；`bankBaseAmount` 是按收款日汇率折算的银行入账；
 * `fxGainLoss = bankBaseAmount - baseAmount`（正=收益，负=损失）。
 */
public record CustomerReceiptPostedEvent(
    long receiptId,
    long companyId,
    long customerId,
    String currency,
    BigDecimal amount,
    BigDecimal baseAmount,
    BigDecimal bankBaseAmount,
    BigDecimal fxGainLoss,
    LocalDate businessDate)
    implements DomainEvent {}
