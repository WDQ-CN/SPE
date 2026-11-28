package com.spe.context.finance.internal;

import java.time.LocalDateTime;

/** 会计期间视图；无记录视为 OPEN。 */
public record FiscalPeriodView(
    Long id,
    int fiscalYear,
    int period,
    FiscalPeriodStatus status,
    Long closedBy,
    LocalDateTime closedAt,
    Long reopenedBy,
    LocalDateTime reopenedAt) {}
