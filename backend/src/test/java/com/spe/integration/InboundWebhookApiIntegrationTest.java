package com.spe.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Map;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

/** E6 入站 Webhook：HMAC 验签、时间窗、来源停用与 eventId 幂等（docs/erp/40，INT-004）。 */
@Transactional
class InboundWebhookApiIntegrationTest extends AbstractIntegrationTest {

  private static final String SECRET = "inbound-secret-123456";
  private static final String SOURCE = "erp-partner";

  @Test
  @DisplayName("入站验签、重放幂等、过期/错误签名拒绝与来源停用")
  void inboundWebhookVerification() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    long companyId = createCompany(admin, "INB-CO");
    JsonNode source =
        performOk(
            authed(
                json(
                    post("/api/integrations/inbound-sources"),
                    Map.of("companyId", companyId, "source", SOURCE, "secret", SECRET)),
                admin));
    long sourceId = source.path("id").asLong();
    assertThat(source.path("status").asText()).isEqualTo("ACTIVE");
    assertThat(source.toString()).doesNotContain(SECRET);

    String payload = "{\"order\":\"SO-1\",\"status\":\"CONFIRMED\"}";
    String timestamp = String.valueOf(Instant.now().getEpochSecond());
    JsonNode first =
        receive(
            SOURCE,
            "evt-1",
            timestamp,
            sign(SECRET, "evt-1", timestamp, "order.updated", payload),
            payload);
    assertThat(first.path("duplicate").asBoolean()).isFalse();
    assertThat(first.path("status").asText()).isEqualTo("RECEIVED");

    JsonNode duplicate =
        receive(
            SOURCE,
            "evt-1",
            timestamp,
            sign(SECRET, "evt-1", timestamp, "order.updated", payload),
            payload);
    assertThat(duplicate.path("duplicate").asBoolean()).isTrue();
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM inbound_webhook_event WHERE source = ?", Long.class, SOURCE))
        .isEqualTo(1L);

    // 换 eventId 重用同一签名的载荷必须被拒绝（签名材料包含 eventId）
    mockMvc
        .perform(
            post("/api/integrations/inbound/" + SOURCE)
                .header("X-SPE-Timestamp", timestamp)
                .header(
                    "X-SPE-Signature",
                    sign(SECRET, "evt-1", timestamp, "order.updated", payload))
                .header("X-SPE-Event-Id", "evt-2")
                .header("X-SPE-Event-Type", "order.updated")
                .contentType("application/json")
                .content(payload))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2275));
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM inbound_webhook_event WHERE source = ?", Long.class, SOURCE))
        .isEqualTo(1L);

    mockMvc
        .perform(
            post("/api/integrations/inbound/" + SOURCE)
                .header("X-SPE-Timestamp", timestamp)
                .header("X-SPE-Signature", "sha256=deadbeef")
                .header("X-SPE-Event-Id", "evt-bad")
                .contentType("application/json")
                .content(payload))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2275));
    String stale = String.valueOf(Instant.now().getEpochSecond() - 600);
    mockMvc
        .perform(
            post("/api/integrations/inbound/" + SOURCE)
                .header("X-SPE-Timestamp", stale)
                .header("X-SPE-Signature", sign(SECRET, "evt-stale", stale, "order.updated", payload))
                .header("X-SPE-Event-Id", "evt-stale")
                .contentType("application/json")
                .content(payload))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2275));

    performOk(
        authed(
            json(
                put("/api/integrations/inbound-sources/" + sourceId + "/status"),
                Map.of("status", "DISABLED", "version", 0)),
            admin));
    String now = String.valueOf(Instant.now().getEpochSecond());
    mockMvc
        .perform(
            post("/api/integrations/inbound/" + SOURCE)
                .header("X-SPE-Timestamp", now)
                .header("X-SPE-Signature", sign(SECRET, "evt-disabled", now, "order.updated", payload))
                .header("X-SPE-Event-Id", "evt-disabled")
                .contentType("application/json")
                .content(payload))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2275));

    JsonNode events =
        performOk(
            authed(
                get("/api/integrations/inbound-events")
                    .param("sourceId", String.valueOf(sourceId)),
                admin));
    assertThat(events.path("total").asInt()).isEqualTo(1);
    assertThat(events.path("list").get(0).path("eventId").asText()).isEqualTo("evt-1");
    assertThat(events.path("list").get(0).has("payload")).isFalse();
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM audit_log WHERE action = 'INBOUND_WEBHOOK_RECEIVE'",
                Long.class))
        .isEqualTo(1L);
  }

  private JsonNode receive(
      String source, String eventId, String timestamp, String signature, String payload)
      throws Exception {
    MvcResult result =
        mockMvc
            .perform(
                post("/api/integrations/inbound/" + source)
                    .header("X-SPE-Timestamp", timestamp)
                    .header("X-SPE-Signature", signature)
                    .header("X-SPE-Event-Id", eventId)
                    .header("X-SPE-Event-Type", "order.updated")
                    .contentType("application/json")
                    .content(payload))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(0))
            .andReturn();
    return objectMapper
        .readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8))
        .path("data");
  }

  private static String sign(
      String secret, String eventId, String timestamp, String eventType, String payload)
      throws Exception {
    Mac mac = Mac.getInstance("HmacSHA256");
    mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
    return "sha256="
        + HexFormat.of()
            .formatHex(
                mac.doFinal(
                    (timestamp + "." + eventId + "." + eventType + "." + payload)
                        .getBytes(StandardCharsets.UTF_8)));
  }

  private long createCompany(String token, String code) throws Exception {
    performOk(
        authed(
            json(
                post("/api/masterdata/companies"),
                Map.of(
                    "code", code, "name", "INB 公司 " + code, "baseCurrency", "CNY", "country", "CN")),
            token));
    return jdbcTemplate.queryForObject(
        "SELECT id FROM company WHERE code = ?", Long.class, code);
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
