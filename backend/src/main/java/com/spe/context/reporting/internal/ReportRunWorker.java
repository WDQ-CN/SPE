package com.spe.context.reporting.internal;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 异步报表 worker：轮询 PENDING 运行并清理过期快照；默认启用，可配置关闭。 */
@Slf4j
@Component
@ConditionalOnProperty(
    prefix = "app.reporting",
    name = "worker-enabled",
    havingValue = "true",
    matchIfMissing = true)
@RequiredArgsConstructor
public class ReportRunWorker {

  private final ReportRunMapper runMapper;
  private final ReportRunExecutor executor;

  @Scheduled(
      fixedDelayString = "${app.reporting.worker-interval-ms:15000}",
      initialDelayString = "${app.reporting.worker-initial-delay-ms:15000}")
  public void processPending() {
    for (ReportRun run : runMapper.findPending(10)) {
      try {
        executor.execute(run.getId());
      } catch (RuntimeException ex) {
        log.error("异步报表调度失败：run={}", run.getId(), ex);
      }
    }
  }

  @Scheduled(cron = "${app.reporting.cleanup-cron:0 0 3 * * *}")
  public void cleanupExpired() {
    int expired = runMapper.expireBefore(LocalDateTime.now(ZoneOffset.UTC));
    if (expired > 0) {
      log.info("清理过期报表快照 {} 条", expired);
    }
  }
}
