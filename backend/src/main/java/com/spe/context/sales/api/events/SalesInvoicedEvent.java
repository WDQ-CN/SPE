package com.spe.context.sales.api.events;

import com.spe.common.event.DomainEvent;
import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 销售发票已开具：财务生成 AR/收入/销项税。
 *
 * <p>`currency/netAmount/...` 为发票币种，`base*` 为按 `exchangeRate` 折算的公司本位币；
 * 财务只过账本位币金额。
 */
public record SalesInvoicedEvent(
    long invoiceId,
    long companyId,
    long customerId,
    String currency,
    BigDecimal exchangeRate,
    BigDecimal netAmount,
    BigDecimal taxAmount,
    BigDecimal totalAmount,
    BigDecimal baseNetAmount,
    BigDecimal baseTaxAmount,
    BigDecimal baseTotalAmount,
    LocalDate businessDate)
    implements DomainEvent {}
