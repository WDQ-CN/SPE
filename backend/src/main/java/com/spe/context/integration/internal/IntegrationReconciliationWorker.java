package com.spe.context.integration.internal;

import java.time.LocalDate;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 集成对账每日扫描（INT-012）；默认开启，可用 `app.integration.reconciliation-enabled=false` 关闭。 */
@Slf4j
@Component
@RequiredArgsConstructor
public class IntegrationReconciliationWorker {

  private final IntegrationReconciliationService reconciliationService;

  @Value("${app.integration.reconciliation-enabled:true}")
  private boolean enabled;

  @Scheduled(
      fixedDelayString = "${app.integration.reconciliation-interval-ms:86400000}",
      initialDelayString = "${app.integration.reconciliation-initial-delay-ms:600000}")
  public void scan() {
    if (!enabled) {
      return;
    }
    try {
      IntegrationReconciliationView.AlertScan result =
          reconciliationService.scanAndAlert(LocalDate.now(java.time.ZoneOffset.UTC));
      if (result.alerted()) {
        log.warn(
            "集成投递差异告警已发送：死信 {}、失败投递 {}、超时未派发 {}",
            result.deadEvents(),
            result.failedDeliveries(),
            result.stalePending());
      }
    } catch (RuntimeException ex) {
      log.error("集成对账扫描失败", ex);
    }
  }
}
