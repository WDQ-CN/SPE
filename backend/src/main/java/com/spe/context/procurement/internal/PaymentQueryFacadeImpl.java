package com.spe.context.procurement.internal;

import com.spe.context.procurement.api.PaidPaymentBrief;
import com.spe.context.procurement.api.PaymentQueryFacade;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** 付款只读门面实现（仅返回 PAID）。 */
@Component
@RequiredArgsConstructor
class PaymentQueryFacadeImpl implements PaymentQueryFacade {

  private final PaymentRequestMapper paymentMapper;

  @Override
  public Optional<PaidPaymentBrief> findPaid(long id, long companyId) {
    return paymentMapper.findPaidById(id, companyId).map(PaymentQueryFacadeImpl::brief);
  }

  @Override
  public List<PaidPaymentBrief> findPaidBetween(
      long companyId, String currency, LocalDate from, LocalDate to) {
    return paymentMapper.findPaidBetween(companyId, currency, from, to).stream()
        .map(PaymentQueryFacadeImpl::brief)
        .toList();
  }

  private static PaidPaymentBrief brief(PaymentRequest payment) {
    return new PaidPaymentBrief(
        payment.getId(),
        payment.getDocNo(),
        payment.getCompanyId(),
        payment.getAmount(),
        payment.getCurrency(),
        payment.getPaidAt());
  }
}
