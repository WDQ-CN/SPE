package com.spe.context.integration.internal;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 定时 outbox 派发；默认关闭，通过 `app.integration.outbox-dispatch-enabled=true` 启用。 */
@Slf4j
@Component
@ConditionalOnProperty(
    prefix = "app.integration",
    name = "outbox-dispatch-enabled",
    havingValue = "true")
@RequiredArgsConstructor
public class OutboxScheduler {

  private final OutboxDispatchCoordinator coordinator;

  @Scheduled(
      fixedDelayString = "${app.integration.outbox-dispatch-interval-ms:60000}",
      initialDelayString = "${app.integration.outbox-dispatch-initial-delay-ms:10000}")
  public void dispatchDue() {
    try {
      int processed = coordinator.dispatchOnce();
      if (processed < 0) {
        log.debug("outbox 派发锁被其他实例持有，跳过本轮");
      } else if (processed > 0) {
        log.info("定时 outbox 派发完成，处理 {} 条事件", processed);
      }
    } catch (RuntimeException ex) {
      log.error("定时 outbox 派发失败", ex);
    }
  }
}
