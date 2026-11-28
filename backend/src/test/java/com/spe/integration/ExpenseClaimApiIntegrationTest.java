package com.spe.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.spe.context.system.api.Role;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

/** E3 费用报销：预算预检、SoD、审批过账、驳回/取消（docs/erp/34 FIN-013）。 */
@Transactional
class ExpenseClaimApiIntegrationTest extends AbstractIntegrationTest {

  @Test
  @DisplayName("费用报销：提交预算预检、自审阻断、审批过账与预算实际、驳回/取消")
  void expenseClaimLifecycle() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    long companyId = createCompany(admin, "EXP-CO");
    long plantId = createPlant(admin, companyId, "EXP-PL");
    long travelExpense = insertAccount(companyId, "6601", "差旅费", "EXPENSE");
    long payable = insertAccount(companyId, "2241", "其他应付款", "LIABILITY");
    insertMapping(companyId, "EXPENSE_CLAIM", "TRAVEL", travelExpense, payable);
    LocalDate today = LocalDate.now(ZoneOffset.UTC);
    createBudget(admin, companyId, today.getYear(), today.getMonthValue(), 1000);

    String claimant = loginAs(admin, "exp-claimant", Role.MANAGER);
    String approver = loginAs(admin, "exp-approver", Role.MANAGER);

    JsonNode claim =
        createClaim(claimant, companyId, plantId, "TRAVEL", 400, today, "出差高铁与住宿");
    long claimId = claim.path("id").asLong();
    assertThat(claim.path("status").asText()).isEqualTo("DRAFT");

    JsonNode submitted =
        performOk(
            authed(
                json(post("/api/finance/expenses/" + claimId + "/submit"), Map.of("version", 0)),
                claimant));
    assertThat(submitted.path("status").asText()).isEqualTo("SUBMITTED");

    mockMvc
        .perform(
            authed(
                json(
                    post("/api/finance/expenses/" + claimId + "/approve"),
                    Map.of("version", submitted.path("version").asInt())),
                claimant))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value(4011));

    JsonNode approved =
        performOk(
            authed(
                json(
                    post("/api/finance/expenses/" + claimId + "/approve"),
                    Map.of("version", submitted.path("version").asInt())),
                approver));
    assertThat(approved.path("status").asText()).isEqualTo("APPROVED");
    assertThat(approved.path("approvedBy").asLong()).isPositive();

    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM finance_journal_entry WHERE source_type = 'EXPENSE_CLAIM'"
                    + " AND source_id = ?",
                Long.class,
                claimId))
        .isEqualTo(1);
    Map<String, BigDecimal> sums =
        jdbcTemplate.query(
            "SELECT SUM(l.debit) AS debit_total, SUM(l.credit) AS credit_total"
                + " FROM finance_journal_line l JOIN finance_journal_entry e ON e.id = l.entry_id"
                + " WHERE e.source_type = 'EXPENSE_CLAIM' AND e.source_id = ?",
            rs -> {
              rs.next();
              return Map.of(
                  "debit", rs.getBigDecimal("debit_total"),
                  "credit", rs.getBigDecimal("credit_total"));
            },
            claimId);
    assertThat(sums.get("debit")).isEqualByComparingTo("400.0000");
    assertThat(sums.get("credit")).isEqualByComparingTo("400.0000");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT actual_amount FROM budget WHERE company_id = ? AND plant_id = 0"
                    + " AND fiscal_year = ? AND fiscal_month = ?",
                BigDecimal.class,
                companyId,
                today.getYear(),
                today.getMonthValue()))
        .isEqualByComparingTo("400.0000");

    // 可用额只剩 600：700 的报销在提交时被预算阻断
    JsonNode over = createClaim(claimant, companyId, plantId, "TRAVEL", 700, today, "超预算");
    mockMvc
        .perform(
            authed(
                json(
                    post("/api/finance/expenses/" + over.path("id").asLong() + "/submit"),
                    Map.of("version", 0)),
                claimant))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2412));

    // 驳回：保留原因，不产生实际发生
    JsonNode rejectClaim = createClaim(claimant, companyId, plantId, "TRAVEL", 100, today, "待驳回");
    long rejectId = rejectClaim.path("id").asLong();
    JsonNode submittedReject =
        performOk(
            authed(
                json(post("/api/finance/expenses/" + rejectId + "/submit"), Map.of("version", 0)),
                claimant));
    JsonNode rejected =
        performOk(
            authed(
                json(
                    post("/api/finance/expenses/" + rejectId + "/reject"),
                    Map.of(
                        "reason", "缺少发票",
                        "version", submittedReject.path("version").asInt())),
                approver));
    assertThat(rejected.path("status").asText()).isEqualTo("REJECTED");
    assertThat(rejected.path("rejectReason").asText()).isEqualTo("缺少发票");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM finance_journal_entry WHERE source_type = 'EXPENSE_CLAIM'"
                    + " AND source_id = ?",
                Long.class,
                rejectId))
        .isZero();

    // 取消：仅报销人且未审批
    JsonNode cancelClaim = createClaim(claimant, companyId, plantId, "MEALS", 50, today, "待取消");
    JsonNode canceled =
        performOk(
            authed(
                json(
                    post("/api/finance/expenses/" + cancelClaim.path("id").asLong() + "/cancel"),
                    Map.of("version", 0)),
                claimant));
    assertThat(canceled.path("status").asText()).isEqualTo("CANCELED");

    JsonNode page =
        performOk(
            authed(
                get("/api/finance/expenses").param("companyId", String.valueOf(companyId)),
                claimant));
    assertThat(page.path("total").asLong()).isEqualTo(4);
  }

  private JsonNode createClaim(
      String token,
      long companyId,
      long plantId,
      String category,
      int amount,
      LocalDate expenseDate,
      String description)
      throws Exception {
    return performOk(
        authed(
            json(
                post("/api/finance/expenses"),
                Map.of(
                    "companyId", companyId,
                    "plantId", plantId,
                    "category", category,
                    "amount", amount,
                    "currency", "CNY",
                    "expenseDate", expenseDate.toString(),
                    "description", description)),
            token));
  }

  private void createBudget(String token, long companyId, int year, int month, int amount)
      throws Exception {
    performOk(
        authed(
            json(
                post("/api/finance/budgets"),
                Map.of(
                    "companyId", companyId,
                    "fiscalYear", year,
                    "fiscalMonth", month,
                    "amount", amount)),
            token));
  }

  @Test
  @DisplayName("PLANT 范围审批人不能审批公司级报销（4009）")
  void plantScopeCannotApproveCompanyLevelClaim() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    long companyId = createCompany(admin, "EXP-SCOPE");
    long plantId = createPlant(admin, companyId, "EXP-SCOPE-PL");
    LocalDate today = LocalDate.now(ZoneOffset.UTC);
    createBudget(admin, companyId, today.getYear(), today.getMonthValue(), 1000);

    String plantApprover = loginAs(admin, "exp-scope-plant", Role.MANAGER);
    jdbcTemplate.update(
        "UPDATE sys_user SET data_scope = 'PLANT', data_company_id = ?, data_plant_id = ?"
            + " WHERE username = ?",
        companyId,
        plantId,
        "exp-scope-plant");
    plantApprover = login("exp-scope-plant", DEFAULT_PASSWORD);

    JsonNode claim = createClaim(admin, companyId, 0, "TRAVEL", 300, today, "公司级差旅");
    long claimId = claim.path("id").asLong();
    JsonNode submitted =
        performOk(
            authed(
                json(
                    post("/api/finance/expenses/" + claimId + "/submit"),
                    Map.of("version", claim.path("version").asInt())),
                admin));
    mockMvc
        .perform(
            authed(
                json(
                    post("/api/finance/expenses/" + claimId + "/approve"),
                    Map.of("version", submitted.path("version").asInt())),
                plantApprover))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value(4009));
  }

  private long insertAccount(long companyId, String code, String name, String type) {
    jdbcTemplate.update(
        "INSERT INTO gl_account (company_id, code, name, account_type, normal_balance,"
            + " requires_cost_center, status, version) VALUES (?, ?, ?, ?, 'DEBIT', 0, 'ACTIVE', 0)",
        companyId,
        code,
        name,
        type);
    return jdbcTemplate.queryForObject(
        "SELECT id FROM gl_account WHERE company_id = ? AND code = ?", Long.class, companyId, code);
  }

  private void insertMapping(
      long companyId, String eventType, String dimension, long debit, long credit) {
    jdbcTemplate.update(
        "INSERT INTO account_mapping (company_id, event_type, dimension, debit_account_id,"
            + " credit_account_id, tax_account_id, valid_from, status, version)"
            + " VALUES (?, ?, ?, ?, ?, NULL, ?, 'ACTIVE', 0)",
        companyId,
        eventType,
        dimension,
        debit,
        credit,
        java.sql.Date.valueOf(LocalDate.now(ZoneOffset.UTC).minusDays(1)));
  }

  private long createCompany(String token, String code) throws Exception {
    performOk(
        authed(
            json(
                post("/api/masterdata/companies"),
                Map.of(
                    "code", code, "name", "报销公司 " + code, "baseCurrency", "CNY", "country", "CN")),
            token));
    return jdbcTemplate.queryForObject(
        "SELECT id FROM company WHERE code = ?", Long.class, code);
  }

  private long createPlant(String token, long companyId, String code) throws Exception {
    performOk(
        authed(
            json(
                post("/api/masterdata/plants"),
                Map.of("companyId", companyId, "code", code, "name", "报销工厂 " + code)),
            token));
    return jdbcTemplate.queryForObject("SELECT id FROM plant WHERE code = ?", Long.class, code);
  }

  private String loginAs(String adminToken, String username, Role role) throws Exception {
    performOk(
        authed(
            json(
                post("/api/users"),
                Map.of(
                    "username", username,
                    "password", DEFAULT_PASSWORD,
                    "name", "费用用例账号",
                    "role", role.name(),
                    "department", "FINANCE")),
            adminToken));
    return login(username, DEFAULT_PASSWORD);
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
