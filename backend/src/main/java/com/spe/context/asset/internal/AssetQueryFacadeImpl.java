package com.spe.context.asset.internal;

import com.spe.context.asset.api.AssetQueryFacade;
import com.spe.context.asset.api.AssetSubledgerSummary;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** {@link AssetQueryFacade} 的实现：只读汇总，实体不出上下文。 */
@Component
@RequiredArgsConstructor
class AssetQueryFacadeImpl implements AssetQueryFacade {

  private final FixedAssetMapper assetMapper;

  @Override
  @Transactional(readOnly = true)
  public AssetSubledgerSummary summarise(long companyId) {
    return assetMapper.summariseActive(companyId);
  }
}
