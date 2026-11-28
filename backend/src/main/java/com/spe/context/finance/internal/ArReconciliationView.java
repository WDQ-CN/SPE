package com.spe.context.finance.internal;

import java.math.BigDecimal;
import java.time.LocalDate;

/** AR 子账与 GL 应收科目对账报告（FIN-004）。 */
public record ArReconciliationView(
    long companyId,
    LocalDate asOf,
    BigDecimal invoicedTotal,
    BigDecimal receivedTotal,
    BigDecimal returnedTotal,
    BigDecimal subledgerBalance,
    BigDecimal glBalance,
    BigDecimal difference,
    boolean reconciled) {}
