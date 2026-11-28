package com.spe.context.workflow.internal;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 工作流 SLA 超时升级 worker（docs/erp/39 BI-007）。 */
@Slf4j
@Component
@RequiredArgsConstructor
public class WorkflowSlaWorker {

  private final WorkflowService workflowService;

  @Value("${app.workflow.sla-enabled:true}")
  private boolean enabled;

  @Scheduled(
      fixedDelayString = "${app.workflow.sla-interval-ms:60000}",
      initialDelayString = "${app.workflow.sla-initial-delay-ms:30000}")
  public void escalateDueTasks() {
    if (!enabled) {
      return;
    }
    try {
      int escalated = workflowService.escalateDueTasks(LocalDateTime.now(ZoneOffset.UTC));
      if (escalated > 0) {
        log.warn("工作流 SLA 升级 {} 个审批任务", escalated);
      }
    } catch (RuntimeException ex) {
      log.error("工作流 SLA 扫描失败", ex);
    }
  }
}
