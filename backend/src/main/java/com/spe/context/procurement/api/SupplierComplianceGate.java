package com.spe.context.procurement.api;

/**
 * 采购端供应商合规门禁（依赖倒置）。
 *
 * <p>证书数据归质量上下文；若 procurement 直接依赖 quality，会与 quality → procurement 的事件依赖
 * 形成上下文环。因此由 procurement 定义端口，quality 提供实现，Spring 注入。
 */
public interface SupplierComplianceGate {

  /** 发送采购订单前调用；不合规时抛业务异常并阻断发送。 */
  void ensureSupplierCanReceiveOrder(long companyId, long supplierId);
}
