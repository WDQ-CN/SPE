package com.spe.context.finance.internal;

import com.spe.context.quality.api.events.QualityCostPostedEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** 质量成本 → 财务过账（同一事务；映射缺失回滚成本登记）。 */
@Component
@RequiredArgsConstructor
public class QualityPostingListener {

  private final JournalPostingService postingService;

  @EventListener
  public void onQualityCostPosted(QualityCostPostedEvent event) {
    postingService.postQualityCost(event);
  }
}
