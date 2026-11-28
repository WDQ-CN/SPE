package com.spe.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.spe.context.reporting.internal.ReportRunWorker;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

/** E6 报表：异步排队/执行、失败重试与过期快照清理（docs/erp/39，BI-003）。 */
@Transactional
class ReportAsyncApiIntegrationTest extends AbstractIntegrationTest {

  @Autowired private ReportRunWorker worker;

  @Test
  @DisplayName("异步报表 PENDING→SUCCESS、失败重试与过期清理")
  void asyncRunRetryAndExpiry() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    long companyId = createCompany(admin, "REP-CO");

    JsonNode queued =
        performOk(
            authed(
                json(
                    post("/api/reports/AUDIT_SUMMARY/runs/async"),
                    Map.of("companyId", companyId, "asOf", LocalDate.now().toString())),
                admin));
    long runId = queued.path("id").asLong();
    assertThat(queued.path("status").asText()).isEqualTo("PENDING");
    mockMvc
        .perform(
            authed(get("/api/reports/runs/" + runId + "/download"), admin))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2292));

    worker.processPending();
    JsonNode success =
        performOk(authed(get("/api/reports/runs/" + runId), admin));
    assertThat(success.path("status").asText()).isEqualTo("SUCCESS");
    assertThat(success.path("attempts").asInt()).isEqualTo(1);
    assertThat(success.path("startedAt").isNull()).isFalse();
    assertThat(success.path("expiresAt").isNull()).isFalse();

    // 人工造一条失败运行 → 重试 → worker 再执行
    jdbcTemplate.update(
        "INSERT INTO report_run (definition_id, company_id, as_of, status, attempts,"
            + " error_message, requested_by) SELECT id, ?, ?, 'FAILED', 1, 'boom', 1"
            + " FROM report_definition WHERE code = 'AUDIT_SUMMARY'",
        companyId,
        java.sql.Date.valueOf(LocalDate.now()));
    Long retryRunId =
        jdbcTemplate.queryForObject(
            "SELECT MAX(id) FROM report_run WHERE company_id = ? AND status = 'FAILED'",
            Long.class,
            companyId);
    JsonNode retried =
        performOk(authed(post("/api/reports/runs/" + retryRunId + "/retry"), admin));
    assertThat(retried.path("status").asText()).isEqualTo("PENDING");
    worker.processPending();
    JsonNode afterRetry =
        performOk(authed(get("/api/reports/runs/" + retryRunId), admin));
    assertThat(afterRetry.path("status").asText()).isEqualTo("SUCCESS");
    assertThat(afterRetry.path("attempts").asInt()).isEqualTo(2);

    // 快照过期：清理后清空结果，保留运行元数据
    jdbcTemplate.update(
        "UPDATE report_run SET expires_at = DATE_SUB(CURRENT_TIMESTAMP(3), INTERVAL 1 DAY)"
            + " WHERE id = ?",
        runId);
    worker.cleanupExpired();
    JsonNode expired =
        performOk(authed(get("/api/reports/runs/" + runId), admin));
    assertThat(expired.path("status").asText()).isEqualTo("EXPIRED");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT result_json IS NULL FROM report_run WHERE id = ?", Boolean.class, runId))
        .isTrue();
  }

  private long createCompany(String token, String code) throws Exception {
    performOk(
        authed(
            json(
                post("/api/masterdata/companies"),
                Map.of(
                    "code", code, "name", "REP 公司 " + code, "baseCurrency", "CNY", "country", "CN")),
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
