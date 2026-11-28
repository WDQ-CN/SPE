package com.spe.context.asset.api;

/**
 * 固定资产只读门面（PAH-005）：财务对账读取资产子账，不复制资产表、也不依赖其 internal。
 */
public interface AssetQueryFacade {

  /** 当前 ACTIVE 资产的原值、累计折旧与净值汇总。 */
  AssetSubledgerSummary summarise(long companyId);
}
