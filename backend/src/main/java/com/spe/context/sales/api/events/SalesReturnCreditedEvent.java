package com.spe.context.sales.api.events;

import com.spe.common.event.DomainEvent;
import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 销售退货已贷项：财务冲减收入/销项税/AR，并恢复库存/成本。
 *
 * <p>金额成对：`currency/net/tax/total/costTotal` 为发票币种，`base*` 为按 `exchangeRate` 折算的
 * 公司本位币；财务只过账本位币金额。
 */
public record SalesReturnCreditedEvent(
    long returnId,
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
    BigDecimal baseCostTotal,
    LocalDate businessDate)
    implements DomainEvent {}
