package com.spe.context.integration.internal;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 集成对账（INT-012）：outbox 与 Webhook 投递的窗口汇总与差异清单。
 *
 * <p>差异口径：死信 / 失败投递 / 超时未派发 / 「outbox 已 SENT 但存在失败投递」。
 * 健康的定义只要求这四项为 0，不对「无订阅」的 SENT 事件报警（那是合法路径）。
 */
public record IntegrationReconciliationView(
    LocalDateTime from,
    LocalDateTime to,
    long outboxPending,
    long outboxSent,
    long outboxFailed,
    long outboxDead,
    long deliveryPending,
    long deliverySent,
    long deliveryFailed,
    long stalePending,
    long sentWithFailedDelivery,
    BigDecimal deliverySuccessRate,
    boolean healthy,
    List<FailedDelivery> failedDeliveries,
    List<SubscriptionStat> subscriptions) {

  public record FailedDelivery(
      long deliveryId,
      long outboxId,
      String eventType,
      long subscriptionId,
      String url,
      int attempts,
      Integer responseStatus,
      String lastError,
      LocalDateTime createdAt) {}

  public record SubscriptionStat(
      long subscriptionId,
      String url,
      long sent,
      long failed,
      long pending) {}

  /** 每日扫描结果：是否需要告警、是否已因当日去重而跳过。 */
  public record AlertScan(boolean alerted, long deadEvents, long failedDeliveries, long stalePending) {}
}
