package com.spe.context.project.api.events;

import com.spe.common.event.DomainEvent;
import java.math.BigDecimal;
import java.time.LocalDate;

/** 项目完工百分比收入确认：借应收，贷收入（docs/erp/38 PAH-007）。 */
public record ProjectPercentageRevenueRecognizedEvent(
    long projectId,
    long recognitionId,
    long companyId,
    String projectNo,
    BigDecimal percentage,
    BigDecimal amount,
    String currency,
    LocalDate businessDate)
    implements DomainEvent {}
