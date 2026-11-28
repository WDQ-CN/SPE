package com.spe.context.sales.api;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/** 客户收款只读门面（银行对账 FIN-016）。 */
public interface CustomerReceiptQueryFacade {

  Optional<PaidReceiptBrief> findReceived(long id, long companyId);

  List<PaidReceiptBrief> findReceivedBetween(
      long companyId, String currency, LocalDate from, LocalDate to);
}
