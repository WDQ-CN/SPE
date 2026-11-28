package com.spe.context.sales.internal;

import com.spe.context.sales.api.CustomerReceiptQueryFacade;
import com.spe.context.sales.api.PaidReceiptBrief;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** 客户收款只读门面实现（POSTED/CLEARED）。 */
@Component
@RequiredArgsConstructor
class CustomerReceiptQueryFacadeImpl implements CustomerReceiptQueryFacade {

  private final CustomerReceiptMapper receiptMapper;

  @Override
  public Optional<PaidReceiptBrief> findReceived(long id, long companyId) {
    return receiptMapper.findReceivedById(id, companyId).map(CustomerReceiptQueryFacadeImpl::brief);
  }

  @Override
  public List<PaidReceiptBrief> findReceivedBetween(
      long companyId, String currency, LocalDate from, LocalDate to) {
    return receiptMapper.findReceivedBetween(companyId, currency, from, to).stream()
        .map(CustomerReceiptQueryFacadeImpl::brief)
        .toList();
  }

  private static PaidReceiptBrief brief(CustomerReceipt receipt) {
    return new PaidReceiptBrief(
        receipt.getId(),
        receipt.getReceiptNo(),
        receipt.getCompanyId(),
        receipt.getAmount(),
        receipt.getCurrency(),
        receipt.getReceivedAt());
  }
}
