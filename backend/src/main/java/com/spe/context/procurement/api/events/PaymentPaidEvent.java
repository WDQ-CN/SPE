package com.spe.context.procurement.api.events;

import com.spe.common.event.DomainEvent;
import java.math.BigDecimal;

/**
 * 付款已登记（W4 → W5）：财务据此生成 AP / 银行 / 汇兑损益分录。
 *
 * <p>`baseAmount` 是按发票汇率折算的 AP 冲减额；`bankBaseAmount` 是按付款日汇率折算的银行支出；
 * `fxGainLoss = bankBaseAmount - baseAmount`（正=损失，负=收益）。
 */
public record PaymentPaidEvent(
    long paymentId,
    long invoiceId,
    long companyId,
    String currency,
    BigDecimal amount,
    BigDecimal baseAmount,
    BigDecimal bankBaseAmount,
    BigDecimal fxGainLoss,
    java.time.LocalDate businessDate)
    implements DomainEvent {}
