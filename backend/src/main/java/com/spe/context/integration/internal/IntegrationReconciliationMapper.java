package com.spe.context.integration.internal;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/** 集成对账 Mapper（窗口 count / 失败清单 / 告警去重）。 */
@Mapper
public interface IntegrationReconciliationMapper {

  @Select(
      """
      <script>
      SELECT COUNT(*) FROM outbox_event
      WHERE created_at &gt;= #{from} AND created_at &lt; #{to}
      <if test="status != null">AND status = #{status}</if>
      </script>
      """)
  long countOutbox(
      @Param("from") LocalDateTime from,
      @Param("to") LocalDateTime to,
      @Param("status") String status);

  @Select(
      """
      <script>
      SELECT COUNT(*) FROM webhook_delivery
      WHERE created_at &gt;= #{from} AND created_at &lt; #{to}
      <if test="status != null">AND status = #{status}</if>
      </script>
      """)
  long countDelivery(
      @Param("from") LocalDateTime from,
      @Param("to") LocalDateTime to,
      @Param("status") String status);

  /** 全量 count（告警扫描用；不受对账窗口限制）。 */
  @Select(
      "<script>SELECT COUNT(*) FROM outbox_event"
          + "<where><if test=\"status != null\">status = #{status}</if></where></script>")
  long countOutboxAll(@Param("status") String status);

  @Select(
      "<script>SELECT COUNT(*) FROM webhook_delivery"
          + "<where><if test=\"status != null\">status = #{status}</if></where></script>")
  long countDeliveryAll(@Param("status") String status);

  /** 超时未派发：PENDING/FAILED 且创建时间早于阈值（说明派发线程/订阅配置可能停滞）。 */
  @Select(
      "SELECT COUNT(*) FROM outbox_event"
          + " WHERE status IN ('PENDING','FAILED') AND created_at < #{staleBefore}")
  long countStalePending(@Param("staleBefore") LocalDateTime staleBefore);

  /** outbox 已 SENT 但同一事件仍有 FAILED 投递（状态不一致，通常只会在人工改库后出现）。 */
  @Select(
      """
      SELECT COUNT(DISTINCT d.outbox_id)
      FROM webhook_delivery d
      JOIN outbox_event o ON o.id = d.outbox_id
      WHERE o.status = 'SENT' AND d.status = 'FAILED'
        AND d.created_at >= #{from} AND d.created_at < #{to}
      """)
  long countSentWithFailedDelivery(
      @Param("from") LocalDateTime from, @Param("to") LocalDateTime to);

  @Select(
      """
      SELECT d.id AS deliveryId, d.outbox_id AS outboxId, o.event_type AS eventType,
             d.subscription_id AS subscriptionId, s.url AS url, d.attempts,
             d.response_status AS responseStatus, d.last_error AS lastError,
             d.created_at AS createdAt
      FROM webhook_delivery d
      JOIN event_subscription s ON s.id = d.subscription_id
      LEFT JOIN outbox_event o ON o.id = d.outbox_id
      WHERE d.status = 'FAILED' AND d.created_at >= #{from} AND d.created_at < #{to}
      ORDER BY d.id DESC LIMIT #{limit}
      """)
  List<IntegrationReconciliationView.FailedDelivery> findFailedDeliveries(
      @Param("from") LocalDateTime from,
      @Param("to") LocalDateTime to,
      @Param("limit") int limit);

  @Select(
      """
      SELECT d.subscription_id AS subscriptionId, s.url AS url,
             SUM(CASE WHEN d.status = 'SENT' THEN 1 ELSE 0 END) AS sent,
             SUM(CASE WHEN d.status = 'FAILED' THEN 1 ELSE 0 END) AS failed,
             SUM(CASE WHEN d.status = 'PENDING' THEN 1 ELSE 0 END) AS pending
      FROM webhook_delivery d
      JOIN event_subscription s ON s.id = d.subscription_id
      WHERE d.created_at >= #{from} AND d.created_at < #{to}
      GROUP BY d.subscription_id, s.url
      ORDER BY d.subscription_id
      """)
  List<IntegrationReconciliationView.SubscriptionStat> findSubscriptionStats(
      @Param("from") LocalDateTime from, @Param("to") LocalDateTime to);

  /** 当日告警去重：唯一键冲突返回 0，表示今天已经告警过。 */
  @Insert(
      """
      INSERT IGNORE INTO integration_reconciliation_alert
        (alert_date, dead_events, failed_deliveries, stale_pending)
      VALUES (#{alertDate}, #{deadEvents}, #{failedDeliveries}, #{stalePending})
      """)
  int insertAlertIfAbsent(
      @Param("alertDate") LocalDate alertDate,
      @Param("deadEvents") long deadEvents,
      @Param("failedDeliveries") long failedDeliveries,
      @Param("stalePending") long stalePending);
}
