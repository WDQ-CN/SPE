package com.spe.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.spe.context.integration.internal.IntegrationReconciliationService;
import com.spe.context.integration.internal.IntegrationReconciliationView;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

/** INT-012 集成对账：窗口汇总、差异清单与按日去重告警。 */
@Transactional
class IntegrationReconciliationApiIntegrationTest extends AbstractIntegrationTest {

  @Autowired private IntegrationReconciliationService reconciliationService;

  @Test
  @DisplayName("对账汇总：SENT/DEAD/超时 PENDING 与失败投递；失败清单带订阅 URL")
  void reconciliationSummarisesDifferences() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    long subscriptionId = insertSubscription();

    long sentEvent = insertOutbox("SENT");
    long sentEvent2 = insertOutbox("SENT");
    long deadEvent = insertOutbox("DEAD");
    long pendingEvent = insertOutbox("PENDING");
    // 超时待发：创建时间早于 stale 阈值（默认 30 分钟）
    jdbcTemplate.update(
        "UPDATE outbox_event SET created_at = ? WHERE id = ?",
        LocalDateTime.now(ZoneOffset.UTC).minusHours(2),
        pendingEvent);
    insertDelivery(sentEvent, subscriptionId, "SENT");
    insertDelivery(sentEvent2, subscriptionId, "SENT");
    insertDelivery(deadEvent, subscriptionId, "FAILED");
    insertDelivery(pendingEvent, subscriptionId, "PENDING");

    JsonNode view =
        performOk(authed(get("/api/integrations/reconciliation"), admin));
    assertThat(view.path("outboxSent").asLong()).isEqualTo(2);
    assertThat(view.path("outboxDead").asLong()).isEqualTo(1);
    assertThat(view.path("outboxPending").asLong()).isEqualTo(1);
    assertThat(view.path("deliverySent").asLong()).isEqualTo(2);
    assertThat(view.path("deliveryFailed").asLong()).isEqualTo(1);
    assertThat(view.path("deliveryPending").asLong()).isEqualTo(1);
    assertThat(view.path("stalePending").asLong()).isEqualTo(1);
    assertThat(view.path("healthy").asBoolean()).isFalse();
    assertThat(view.path("deliverySuccessRate").decimalValue()).isEqualByComparingTo("0.5");
    assertThat(view.path("failedDeliveries")).hasSize(1);
    assertThat(view.path("failedDeliveries").get(0).path("url").asText()).isEqualTo("http://127.0.0.1:9/hook");
    assertThat(view.path("subscriptions")).hasSize(1);
    assertThat(view.path("subscriptions").get(0).path("sent").asLong()).isEqualTo(2);

    mockMvc
        .perform(
            authed(
                get("/api/integrations/reconciliation")
                    .param("from", "2026-01-02T00:00:00")
                    .param("to", "2026-01-01T00:00:00"),
                admin))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2001));
  }

  @Test
  @DisplayName("每日扫描：差异非零首次告警、同日去重、通知与审计各一条；健康时不再告警")
  void scanAlertsOncePerDay() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    long subscriptionId = insertSubscription();
    long deadEvent = insertOutbox("DEAD");
    insertDelivery(deadEvent, subscriptionId, "FAILED");

    LocalDate today = LocalDate.now(ZoneOffset.UTC);
    // 全量套件里其他用例会留下通知/审计，只能按增量断言；
    // 通知按收件人逐条写（ADMIN/MANAGER 池会被其他非事务用例撑大），断言「有增加且同日不重复」。
    long notificationsBefore =
        jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM notification WHERE type = 'INTEGRATION_DELIVERY_ALERT'",
            Long.class);
    long auditsBefore =
        jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM audit_log WHERE action = 'INTEGRATION_RECONCILIATION_ALERT'",
            Long.class);
    IntegrationReconciliationView.AlertScan first = reconciliationService.scanAndAlert(today);
    assertThat(first.alerted()).isTrue();
    assertThat(first.deadEvents()).isPositive();
    assertThat(first.failedDeliveries()).isPositive();
    long notificationsAfterFirst =
        jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM notification WHERE type = 'INTEGRATION_DELIVERY_ALERT'",
            Long.class);
    assertThat(notificationsAfterFirst).isGreaterThan(notificationsBefore);
    IntegrationReconciliationView.AlertScan second = reconciliationService.scanAndAlert(today);
    assertThat(second.alerted()).isFalse();
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM notification WHERE type = 'INTEGRATION_DELIVERY_ALERT'",
                Long.class))
        .isEqualTo(notificationsAfterFirst);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM audit_log WHERE action = 'INTEGRATION_RECONCILIATION_ALERT'",
                Long.class))
        .isEqualTo(auditsBefore + 1);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM integration_reconciliation_alert WHERE alert_date = ?",
                Long.class,
                today))
        .isEqualTo(1);
  }

  private long insertSubscription() {
    jdbcTemplate.update(
        "INSERT INTO event_subscription (company_id, url, secret, event_types, status, created_by,"
            + " version) VALUES (1, 'http://127.0.0.1:9/hook', 'reconcile-secret-123456',"
            + " 'TEST_EVENT', 'ACTIVE', 1, 0)");
    return jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
  }

  private long insertOutbox(String status) {
    jdbcTemplate.update(
        "INSERT INTO outbox_event (event_type, aggregate_id, payload, status, attempts)"
            + " VALUES ('TEST_EVENT', NULL, '{}', ?, 0)",
        status);
    return jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
  }

  private void insertDelivery(long outboxId, long subscriptionId, String status) {
    // 显式用 Integer 变量：三元里混 int 与 null 会触发拆箱，PENDING 行直接 NPE
    Integer responseStatus =
        "SENT".equals(status) ? Integer.valueOf(200) : ("FAILED".equals(status) ? Integer.valueOf(500) : null);
    String lastError = "FAILED".equals(status) ? "HTTP 500" : null;
    jdbcTemplate.update(
        "INSERT INTO webhook_delivery (outbox_id, subscription_id, status, attempts,"
            + " response_status, last_error) VALUES (?, ?, ?, 1, ?, ?)",
        outboxId,
        subscriptionId,
        status,
        responseStatus,
        lastError);
  }

  private JsonNode performOk(AbstractMockHttpServletRequestBuilder<?> request) throws Exception {
    MvcResult result =
        mockMvc
            .perform(request)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(0))
            .andReturn();
    return objectMapper
        .readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8))
        .path("data");
  }
}
