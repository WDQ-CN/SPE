package com.spe.context.project.api.events;

import com.spe.common.event.DomainEvent;
import java.math.BigDecimal;
import java.time.LocalDate;

/** 项目里程碑收入确认：借应收，贷收入。 */
public record ProjectRevenueRecognizedEvent(
    long projectId,
    long milestoneId,
    long companyId,
    String projectNo,
    BigDecimal amount,
    String currency,
    LocalDate businessDate)
    implements DomainEvent {}
