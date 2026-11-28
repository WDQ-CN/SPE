package com.spe.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.spe.context.reporting.internal.ReportScheduleWorker;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

/** E6 报表周期调度（docs/erp/39）。 */
@Transactional
class ReportScheduleApiIntegrationTest extends AbstractIntegrationTest {

  @Autowired private ReportScheduleWorker scheduleWorker;

  @Test
  @DisplayName("周期调度创建/启停/删除；到期入队异步报表并推进下次时间")
  void scheduleEnqueuesDueReportRun() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    long companyId = createCompany(admin, "RPT-SCH-CO");

    JsonNode schedule =
        performOk(
            authed(
                json(
                    post("/api/reports/schedules"),
                    Map.of(
                        "companyId", companyId,
                        "code", "INVENTORY_STOCK",
                        "cronExpression", "0 0 0 * * *",
                        "offsetDays", 1)),
                admin));
    long scheduleId = schedule.path("id").asLong();
    assertThat(schedule.path("enabled").asBoolean()).isTrue();
    assertThat(schedule.path("code").asText()).isEqualTo("INVENTORY_STOCK");
    assertThat(schedule.path("nextRunAt").asText()).isNotBlank();

    JsonNode listed =
        performOk(
            authed(
                get("/api/reports/schedules").param("companyId", String.valueOf(companyId)),
                admin));
    assertThat(listed.size()).isEqualTo(1);

    mockMvc
        .perform(
            authed(
                json(
                    post("/api/reports/schedules"),
                    Map.of(
                        "companyId", companyId,
                        "code", "INVENTORY_STOCK",
                        "cronExpression", "0 0 * * *")),
                admin))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2294));
    mockMvc
        .perform(
            authed(
                json(
                    post("/api/reports/schedules"),
                    Map.of(
                        "companyId", companyId,
                        "code", "NOT_A_REPORT",
                        "cronExpression", "0 0 0 * * *")),
                admin))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2290));

    // 把下次时间提前，worker 应入队一条异步报表
    jdbcTemplate.update(
        "UPDATE report_schedule SET next_run_at = ? WHERE id = ?",
        LocalDateTime.now(ZoneOffset.UTC).minusMinutes(1),
        scheduleId);
    scheduleWorker.processDue();

    Long runCount =
        jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM report_run WHERE company_id = ?", Long.class, companyId);
    assertThat(runCount).isEqualTo(1);
    LocalDate asOf =
        jdbcTemplate.queryForObject(
            "SELECT as_of FROM report_run WHERE company_id = ? ORDER BY id DESC LIMIT 1",
            LocalDate.class,
            companyId);
    assertThat(asOf).isEqualTo(LocalDate.now(ZoneOffset.UTC).minusDays(1));
    LocalDateTime nextRunAt =
        jdbcTemplate.queryForObject(
            "SELECT next_run_at FROM report_schedule WHERE id = ?", LocalDateTime.class, scheduleId);
    assertThat(nextRunAt).isAfter(LocalDateTime.now(ZoneOffset.UTC));

    JsonNode disabled =
        performOk(authed(post("/api/reports/schedules/" + scheduleId + "/disable"), admin));
    assertThat(disabled.path("enabled").asBoolean()).isFalse();
    jdbcTemplate.update(
        "UPDATE report_schedule SET next_run_at = ? WHERE id = ?",
        LocalDateTime.now(ZoneOffset.UTC).minusMinutes(1),
        scheduleId);
    scheduleWorker.processDue();
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM report_run WHERE company_id = ?", Long.class, companyId))
        .isEqualTo(1);

    performOk(authed(delete("/api/reports/schedules/" + scheduleId), admin));
    JsonNode afterDelete =
        performOk(
            authed(
                get("/api/reports/schedules").param("companyId", String.valueOf(companyId)),
                admin));
    assertThat(afterDelete.size()).isZero();
  }

  private long createCompany(String token, String code) throws Exception {
    performOk(
        authed(
            json(
                post("/api/masterdata/companies"),
                Map.of("code", code, "name", "报表调度公司 " + code, "baseCurrency", "CNY", "country", "CN")),
            token));
    Long id = jdbcTemplate.queryForObject("SELECT id FROM company WHERE code = ?", Long.class, code);
    if (id == null) {
      throw new IllegalStateException("公司不存在：" + code);
    }
    return id;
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
