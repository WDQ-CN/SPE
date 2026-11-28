package com.spe.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;

/** E5 质量：质量成本分类与财务过账（docs/erp/37，QMS-011）。 */
class QualityCostApiIntegrationTest extends AbstractIntegrationTest {

  @Test
  @DisplayName("质量成本登记同事务过账；映射缺失回滚登记")
  void qualityCostPostsToGlAndRollsBackWithoutMapping() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    long companyId = createCompany(admin, "QCOST-CO");
    long expense = insertAccount(companyId, "6601", "质量费用", "EXPENSE", "DEBIT");
    long accrual = insertAccount(companyId, "2241", "质量成本预提", "LIABILITY", "CREDIT");
    insertMapping(companyId, "QUALITY_COST", expense, accrual);

    JsonNode cost =
        performOk(
            authed(
                json(
                    post("/api/quality/costs"),
                    Map.of(
                        "companyId", companyId,
                        "costType", "PREVENTION",
                        "amount", 1234.56,
                        "currency", "cny",
                        "costDate", LocalDate.now().toString(),
                        "description", "供应商质量培训")),
                admin));
    long costId = cost.path("id").asLong();
    assertThat(cost.path("costNo").asText()).startsWith("QC-");
    assertThat(cost.path("currency").asText()).isEqualTo("CNY");
    assertThat(cost.path("amount").decimalValue()).isEqualByComparingTo("1234.5600");

    JsonNode page =
        performOk(
            authed(
                get("/api/quality/costs")
                    .param("companyId", String.valueOf(companyId))
                    .param("costType", "PREVENTION"),
                admin));
    assertThat(page.path("total").asLong()).isEqualTo(1);
    assertThat(page.path("list").get(0).path("costNo").asText())
        .isEqualTo(cost.path("costNo").asText());

    Long entryId =
        jdbcTemplate.queryForObject(
            "SELECT id FROM finance_journal_entry WHERE source_type = 'QUALITY_COST' AND source_id = ?",
            Long.class,
            costId);
    assertThat(entryId).isNotNull();
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT total_amount FROM finance_journal_entry WHERE id = ?",
                java.math.BigDecimal.class,
                entryId))
        .isEqualByComparingTo("1234.5600");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT SUM(debit) FROM finance_journal_line WHERE entry_id = ?",
                java.math.BigDecimal.class,
                entryId))
        .isEqualByComparingTo("1234.5600");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT SUM(credit) FROM finance_journal_line WHERE entry_id = ?",
                java.math.BigDecimal.class,
                entryId))
        .isEqualByComparingTo("1234.5600");

    // 无映射：过账失败，成本登记随之回滚
    long unmappedCompany = createCompany(admin, "QCOST-NOMAP");
    mockMvc
        .perform(
            authed(
                json(
                    post("/api/quality/costs"),
                    Map.of(
                        "companyId", unmappedCompany,
                        "costType", "APPRAISAL",
                        "amount", 50)),
                admin))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2402));
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM quality_cost WHERE company_id = ?", Long.class, unmappedCompany))
        .isZero();
  }

  private long createCompany(String token, String code) throws Exception {
    performOk(
        authed(
            json(
                post("/api/masterdata/companies"),
                Map.of("code", code, "name", "质量成本公司 " + code, "baseCurrency", "CNY", "country", "CN")),
            token));
    return idOf("company", code);
  }

  private long insertAccount(
      long companyId, String code, String name, String type, String normalBalance) {
    jdbcTemplate.update(
        "INSERT INTO gl_account (company_id, code, name, account_type, normal_balance,"
            + " requires_cost_center, status, version) VALUES (?, ?, ?, ?, ?, 0, 'ACTIVE', 0)",
        companyId,
        code,
        name,
        type,
        normalBalance);
    Long id =
        jdbcTemplate.queryForObject(
            "SELECT id FROM gl_account WHERE company_id = ? AND code = ?", Long.class, companyId, code);
    if (id == null) {
      throw new IllegalStateException("科目不存在：" + code);
    }
    return id;
  }

  private void insertMapping(long companyId, String eventType, long debit, long credit) {
    jdbcTemplate.update(
        "INSERT INTO account_mapping (company_id, event_type, dimension, debit_account_id,"
            + " credit_account_id, tax_account_id, valid_from, status, version)"
            + " VALUES (?, ?, '', ?, ?, NULL, ?, 'ACTIVE', 0)",
        companyId,
        eventType,
        debit,
        credit,
        java.sql.Date.valueOf(LocalDate.now().minusDays(1)));
  }

  private long idOf(String table, String code) {
    Long id = jdbcTemplate.queryForObject("SELECT id FROM " + table + " WHERE code = ?", Long.class, code);
    if (id == null) {
      throw new IllegalStateException(table + " 不存在：" + code);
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
