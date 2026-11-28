package com.spe.context.masterdata.internal;

import com.spe.context.masterdata.api.CurrencyRateType;
import com.spe.context.masterdata.api.MasterDataStatus;
import java.math.BigDecimal;
import java.time.LocalDate;

/** 汇率视图。 */
public record CurrencyRateView(
    long id,
    long companyId,
    String currency,
    CurrencyRateType rateType,
    BigDecimal rate,
    LocalDate validFrom,
    String source,
    MasterDataStatus status,
    int version) {

  static CurrencyRateView of(CurrencyRate rate) {
    return new CurrencyRateView(
        rate.getId(),
        rate.getCompanyId(),
        rate.getCurrency(),
        rate.getRateType(),
        rate.getRate(),
        rate.getValidFrom(),
        rate.getSource(),
        rate.getStatus(),
        rate.getVersion());
  }
}
