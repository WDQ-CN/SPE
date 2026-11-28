package com.spe.context.sales.internal;

import com.spe.context.sales.api.ArSubledgerSummary;
import com.spe.context.sales.api.SalesArQueryFacade;
import java.math.BigDecimal;
import java.time.LocalDate;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** {@link SalesArQueryFacade} 的实现：只读汇总，实体不出上下文。 */
@Component
@RequiredArgsConstructor
class SalesArQueryFacadeImpl implements SalesArQueryFacade {

  private final SalesInvoiceMapper invoiceMapper;
  private final CustomerReceiptMapper receiptMapper;
  private final SalesReturnMapper returnMapper;

  @Override
  @Transactional(readOnly = true)
  public ArSubledgerSummary summarise(long companyId, LocalDate asOf) {
    BigDecimal invoiced = invoiceMapper.sumIssuedTotalAsOf(companyId, asOf);
    BigDecimal received = receiptMapper.sumReceivedAsOf(companyId, asOf);
    BigDecimal returned = returnMapper.sumCreditedAsOf(companyId, asOf);
    return new ArSubledgerSummary(
        invoiced, received, returned, invoiced.subtract(received).subtract(returned));
  }
}
