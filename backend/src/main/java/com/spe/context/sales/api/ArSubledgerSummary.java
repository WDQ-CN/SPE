package com.spe.context.sales.api;

import java.math.BigDecimal;

/** 客户应收子账汇总（FIN-004 的 AR 对账输入）。 */
public record ArSubledgerSummary(
    BigDecimal invoicedTotal,
    BigDecimal receivedTotal,
    BigDecimal returnedTotal,
    BigDecimal balance) {}
