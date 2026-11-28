package com.spe.context.masterdata.internal;

import com.spe.context.masterdata.api.CurrencyRateBrief;
import com.spe.context.masterdata.api.CurrencyRateQueryFacade;
import com.spe.context.masterdata.api.CurrencyRateType;
import java.time.LocalDate;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** {@link CurrencyRateQueryFacade} 的实现：只读查询，实体不出上下文。 */
@Component
@RequiredArgsConstructor
class CurrencyRateQueryFacadeImpl implements CurrencyRateQueryFacade {

  private final CurrencyRateMapper rateMapper;

  @Override
  @Transactional(readOnly = true)
  public Optional<CurrencyRateBrief> findEffective(
      long companyId, String currency, CurrencyRateType rateType, LocalDate date) {
    if (currency == null || currency.isBlank() || rateType == null || date == null) {
      return Optional.empty();
    }
    return rateMapper
        .findEffective(companyId, currency.trim().toUpperCase(), rateType, date)
        .map(
            rate ->
                new CurrencyRateBrief(
                    rate.getCurrency(),
                    rate.getRateType(),
                    rate.getRate(),
                    rate.getValidFrom(),
                    rate.getSource()));
  }
}
