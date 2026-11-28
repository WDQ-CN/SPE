package com.spe.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

/** QMS-012 供应商 scorecard：绩效/质量/交付加权、缺失维度归一与风险分级。 */
@Transactional
class SupplierScorecardApiIntegrationTest extends AbstractIntegrationTest {

  @Test
  @DisplayName("scorecard：绩效 80/质量 50/交付 50 → 65 MEDIUM；数据范围生效")
  void supplierScorecardCombinesDimensions() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    long companyId = createCompany(admin, "SCORE-CO");
    long supplierId = createSupplier("SCORE-SUP");
    LocalDate today = LocalDate.now(ZoneOffset.UTC);
    int year = today.getYear();
    int quarter = (today.getMonthValue() - 1) / 3 + 1;

    jdbcTemplate.update(
        "INSERT INTO eval_task (name, year, quarter, template_version_id, deadline, status, version)"
            + " VALUES ('Scorecard 任务', ?, ?, 1, ?, 'IN_PROGRESS', 0)",
        year,
        quarter,
        java.sql.Date.valueOf(today.plusDays(5)));
    Long taskId =
        jdbcTemplate.queryForObject(
            "SELECT id FROM eval_task WHERE name = 'Scorecard 任务'", Long.class);
    jdbcTemplate.update(
        "INSERT INTO task_supplier (task_id, supplier_id, status, current_node, total_score,"
            + " total_grade, version) VALUES (?, ?, 'EFFECTIVE', 0, 80.00, 'B', 0)",
        taskId,
        supplierId);
    jdbcTemplate.update(
        "INSERT INTO inspection_order (order_no, company_id, plan_id, item_id, supplier_id, qty,"
            + " status, created_by, created_at)"
            + " VALUES ('SCORE-IQC-1', ?, 1, 1, ?, 10, 'PASSED', 1, ?)",
        companyId,
        supplierId,
        LocalDateTime.now(ZoneOffset.UTC));
    jdbcTemplate.update(
        "INSERT INTO inspection_order (order_no, company_id, plan_id, item_id, supplier_id, qty,"
            + " status, created_by, created_at)"
            + " VALUES ('SCORE-IQC-2', ?, 1, 1, ?, 10, 'FAILED', 1, ?)",
        companyId,
        supplierId,
        LocalDateTime.now(ZoneOffset.UTC));
    jdbcTemplate.update(
        "INSERT INTO purchase_order (doc_no, company_id, supplier_id, plant_id, currency, amount,"
            + " status, created_by, created_at)"
            + " VALUES ('SCORE-PO-1', ?, ?, 1, 'CNY', 100, 'RECEIVED', 1, ?)",
        companyId,
        supplierId,
        LocalDateTime.now(ZoneOffset.UTC));
    jdbcTemplate.update(
        "INSERT INTO purchase_order (doc_no, company_id, supplier_id, plant_id, currency, amount,"
            + " status, created_by, created_at)"
            + " VALUES ('SCORE-PO-2', ?, ?, 1, 'CNY', 100, 'APPROVED', 1, ?)",
        companyId,
        supplierId,
        LocalDateTime.now(ZoneOffset.UTC));

    JsonNode cards =
        performOk(
            authed(
                get("/api/analytics/supplier-scorecards")
                    .param("companyId", String.valueOf(companyId))
                    .param("year", String.valueOf(year))
                    .param("quarter", String.valueOf(quarter)),
                admin));
    assertThat(cards.path("rows")).hasSize(1);
    JsonNode row = cards.path("rows").get(0);
    assertThat(row.path("performanceScore").decimalValue()).isEqualByComparingTo("80.00");
    assertThat(row.path("qualityScore").decimalValue()).isEqualByComparingTo("50.00");
    assertThat(row.path("inspectionPassRate").decimalValue()).isEqualByComparingTo("50.00");
    assertThat(row.path("deliveryScore").decimalValue()).isEqualByComparingTo("50.00");
    assertThat(row.path("compositeScore").decimalValue()).isEqualByComparingTo("65.00");
    assertThat(row.path("riskLevel").asText()).isEqualTo("MEDIUM");
  }

  private long createSupplier(String code) {
    jdbcTemplate.update(
        "INSERT INTO supplier (code, name, category, status, version)"
            + " VALUES (?, ?, '电子', 'ENABLED', 0)",
        code,
        "评分供应商 " + code);
    return jdbcTemplate.queryForObject(
        "SELECT id FROM supplier WHERE code = ?", Long.class, code);
  }

  private long createCompany(String token, String code) throws Exception {
    performOk(
        authed(
            json(
                post("/api/masterdata/companies"),
                java.util.Map.of(
                    "code", code, "name", "评分公司 " + code, "baseCurrency", "CNY", "country", "CN")),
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
