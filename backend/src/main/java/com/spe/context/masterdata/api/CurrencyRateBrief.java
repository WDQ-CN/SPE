package com.spe.context.masterdata.api;

import java.math.BigDecimal;
import java.time.LocalDate;

/** 生效汇率投影（跨上下文只读契约）。 */
public record CurrencyRateBrief(
    String currency,
    CurrencyRateType rateType,
    BigDecimal rate,
    LocalDate validFrom,
    String source) {}
