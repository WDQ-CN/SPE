package com.spe.context.finance.internal;

import com.spe.context.project.api.events.ProjectPercentageRevenueRecognizedEvent;
import com.spe.context.project.api.events.ProjectRevenueRecognizedEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** 项目收入里程碑 → 财务过账（同一事务；映射缺失回滚收入确认）。 */
@Component
@RequiredArgsConstructor
public class ProjectPostingListener {

  private final JournalPostingService postingService;

  @EventListener
  public void onRevenueRecognized(ProjectRevenueRecognizedEvent event) {
    postingService.postProjectRevenue(event);
  }

  @EventListener
  public void onPercentageRevenueRecognized(ProjectPercentageRevenueRecognizedEvent event) {
    postingService.postProjectPercentageRevenue(event);
  }
}
