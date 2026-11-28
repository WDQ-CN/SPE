package com.spe.context.quality.api.events;

import com.spe.common.event.DomainEvent;
import java.math.BigDecimal;
import java.time.LocalDate;

/** 质量成本已登记（quality → finance 同步过账）。 */
public record QualityCostPostedEvent(
    long costId,
    String costNo,
    long companyId,
    String costType,
    BigDecimal amount,
    String currency,
    LocalDate businessDate)
    implements DomainEvent {}
