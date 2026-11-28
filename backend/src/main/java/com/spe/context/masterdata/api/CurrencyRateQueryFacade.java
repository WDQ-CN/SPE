package com.spe.context.masterdata.api;

import java.time.LocalDate;
import java.util.Optional;

/**
 * 汇率只读门面：交易上下文按公司/币种/类型/业务日期取生效汇率，不依赖 masterdata internal。
 */
public interface CurrencyRateQueryFacade {

  /** 取 date 当天生效、且 valid_from 最近的 ACTIVE 汇率；无生效记录返回空。 */
  Optional<CurrencyRateBrief> findEffective(
      long companyId, String currency, CurrencyRateType rateType, LocalDate date);
}
