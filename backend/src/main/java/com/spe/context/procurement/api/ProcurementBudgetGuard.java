package com.spe.context.procurement.api;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 采购预算守卫端口（docs/erp/32 P2P-014、34 FIN-013）。
 *
 * <p>接口由采购上下文定义（它需要"能否提交/审批"的判断），由财务上下文实现；这样采购不依赖
 * 财务的实现包，依赖方向保持单向。没有有效预算时视为不控制。币种/本位币判断由实现方负责。
 */
public interface ProcurementBudgetGuard {

  /** PR 提交前检查公司级可用预算；超预算抛 2412。 */
  void checkRequisitionBudget(
      long companyId, String currency, BigDecimal amount, LocalDate date);

  /**
   * PO 审批时占用公司/工厂预算。
   *
   * @return 是否实际占用（无预算或非本位币时返回 false）
   */
  boolean commitPurchaseOrderBudget(
      long companyId,
      long plantId,
      long purchaseOrderId,
      String currency,
      BigDecimal amount,
      LocalDate date,
      boolean override,
      String overrideReason,
      long operatorId);

  /** PO 取消时释放占用；无占用时为 no-op。 */
  void releasePurchaseOrderBudget(long purchaseOrderId);
}
