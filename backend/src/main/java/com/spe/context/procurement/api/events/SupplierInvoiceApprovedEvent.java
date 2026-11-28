package com.spe.context.procurement.api.events;

import com.spe.common.event.DomainEvent;
import java.math.BigDecimal;

/**
 * 供应商发票已批准（W4 → W5）：财务据此生成 GR/IR、进项税与 AP 分录。
 *
 * <p>事件在审批事务内发布；金额是发票事实，不含行明细。`currency/netAmount/...` 为发票币种，
 * `base*` 为按 `exchangeRate` 折算的公司本位币，财务只过账本位币金额。幂等由来源单据唯一键保证。
 */
public record SupplierInvoiceApprovedEvent(
    long invoiceId,
    long companyId,
    String currency,
    BigDecimal exchangeRate,
    BigDecimal netAmount,
    BigDecimal taxAmount,
    BigDecimal totalAmount,
    BigDecimal baseNetAmount,
    BigDecimal baseTaxAmount,
    BigDecimal baseTotalAmount,
    java.time.LocalDate businessDate)
    implements DomainEvent {}
