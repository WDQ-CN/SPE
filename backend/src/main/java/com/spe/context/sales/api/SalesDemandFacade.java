package com.spe.context.sales.api;

import java.util.List;

/** 销售需求只读门面：MRP 读取「已确认但未发货」的订单剩余量，不直接依赖销售表。 */
public interface SalesDemandFacade {

  List<SalesDemandLine> openDemand(long companyId);

  /**
   * 按物料 + 月份汇总**已发货**数量（不含取消），供预测准确率回算（MFG-010）。
   * period 为 `YYYY-MM`，闭区间；只读聚合，不暴露销售实体。
   */
  List<SalesShippedPeriod> shippedByPeriod(
      long companyId, String fromPeriod, String toPeriod);
}
