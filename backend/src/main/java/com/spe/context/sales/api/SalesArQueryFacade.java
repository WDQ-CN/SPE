package com.spe.context.sales.api;

import java.time.LocalDate;

/**
 * 应收子账只读门面（FIN-004）：财务对账读取销售发票/收款/贷项事实，不复制销售表、也不依赖
 * 其 internal。
 */
public interface SalesArQueryFacade {

  /**
   * 截至 asOf 的已开票总额 - 已收款 - 已贷项 = 应收余额。
   *
   * <p>发票按 `issued_at`、收款按 `received_at`、贷项按 `credited_at` 截断，与 GL 的
   * `entry_date` 口径一致；作废发票不进入子账（当前 VOID 也不生成反冲凭证，差异如实暴露）。
   */
  ArSubledgerSummary summarise(long companyId, LocalDate asOf);
}
