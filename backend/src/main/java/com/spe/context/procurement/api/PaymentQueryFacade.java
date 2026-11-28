package com.spe.context.procurement.api;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/** 付款只读门面（银行对账 FIN-016）。 */
public interface PaymentQueryFacade {

  Optional<PaidPaymentBrief> findPaid(long id, long companyId);

  List<PaidPaymentBrief> findPaidBetween(
      long companyId, String currency, LocalDate from, LocalDate to);
}
