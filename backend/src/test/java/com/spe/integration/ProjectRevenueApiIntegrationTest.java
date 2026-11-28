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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

/** E5 项目收入：里程碑确认、合同上限守卫与 GL 过账（docs/erp/38，PAH-007）。 */
@Transactional
class ProjectRevenueApiIntegrationTest extends AbstractIntegrationTest {

  @Test
  @DisplayName("项目里程碑确认收入、合同金额守卫与借应收贷收入")
  void milestoneRevenueAndPosting() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    String approver = loginAs(admin, "prj-rev-approver", Role.ADMIN);
    long companyId = createCompany(admin, "PRV-CO");
    long receivable = createAccount(admin, companyId, "PRV-AR", "应收账款", "ASSET", "DEBIT");
    long revenue = createAccount(admin, companyId, "PRV-REV", "项目收入", "REVENUE", "CREDIT");
    createMapping(admin, companyId, "PROJECT_REVENUE", receivable, revenue);

    JsonNode project =
        performOk(
            authed(
                json(
                    post("/api/projects"),
                    Map.of(
                        "companyId", companyId,
                        "name", "收入确认项目",
                        "currency", "CNY",
                        "contractAmount", 1000,
                        "defaultLaborRate", 50,
                        "startDate", LocalDate.now(ZoneOffset.UTC).toString())),
                admin));
    long projectId = project.path("id").asLong();
    assertThat(project.path("contractAmount").decimalValue()).isEqualByComparingTo("1000.0000");
    performOk(authed(post("/api/projects/" + projectId + "/approve"), approver));
    performOk(authed(post("/api/projects/" + projectId + "/activate"), approver));

    JsonNode withMilestone =
        performOk(
            authed(
                json(
                    post("/api/projects/" + projectId + "/milestones"),
                    Map.of("name", "设计交付", "amount", 400)),
                admin));
    long milestoneId = withMilestone.path("milestones").get(0).path("id").asLong();
    assertThat(withMilestone.path("milestones").get(0).path("status").asText())
        .isEqualTo("PLANNED");

    JsonNode recognized =
        performOk(
            authed(
                post(
                    "/api/projects/"
                        + projectId
                        + "/milestones/"
                        + milestoneId
                        + "/recognize"),
                admin));
    assertThat(recognized.path("revenueRecognized").decimalValue())
        .isEqualByComparingTo("400.0000");
    assertThat(recognized.path("milestones").get(0).path("status").asText())
        .isEqualTo("RECOGNIZED");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM finance_journal_entry"
                    + " WHERE source_type = 'PROJECT_REVENUE' AND source_id = ?",
                Long.class,
                milestoneId))
        .isEqualTo(1L);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT total_amount FROM finance_journal_entry"
                    + " WHERE source_type = 'PROJECT_REVENUE' AND source_id = ?",
                BigDecimal.class,
                milestoneId))
        .isEqualByComparingTo("400.0000");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT debit FROM finance_journal_line l JOIN finance_journal_entry e"
                    + " ON e.id = l.entry_id WHERE e.source_type = 'PROJECT_REVENUE'"
                    + " AND e.source_id = ? AND l.account_id = ?",
                BigDecimal.class,
                milestoneId,
                receivable))
        .isEqualByComparingTo("400.0000");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT credit FROM finance_journal_line l JOIN finance_journal_entry e"
                    + " ON e.id = l.entry_id WHERE e.source_type = 'PROJECT_REVENUE'"
                    + " AND e.source_id = ? AND l.account_id = ?",
                BigDecimal.class,
                milestoneId,
                revenue))
        .isEqualByComparingTo("400.0000");

    // 同里程碑重复确认 → 2908
    mockMvc
        .perform(
            authed(
                post(
                    "/api/projects/"
                        + projectId
                        + "/milestones/"
                        + milestoneId
                        + "/recognize"),
                admin))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2908));
    // 里程碑总额超合同 400 + 700 > 1000 → 2909
    mockMvc
        .perform(
            authed(
                json(
                    post("/api/projects/" + projectId + "/milestones"),
                    Map.of("name", "超合同", "amount", 700)),
                admin))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2909));

    JsonNode second =
        performOk(
            authed(
                json(
                    post("/api/projects/" + projectId + "/milestones"),
                    Map.of("name", "上线交付", "amount", 600)),
                admin));
    long secondId = second.path("milestones").get(1).path("id").asLong();
    JsonNode fullyRecognized =
        performOk(
            authed(
                post("/api/projects/" + projectId + "/milestones/" + secondId + "/recognize"),
                admin));
    assertThat(fullyRecognized.path("revenueRecognized").decimalValue())
        .isEqualByComparingTo("1000.0000");
  }

  @Test
  @DisplayName("完工百分比收入：实际成本/预算、差额确认、重复确认阻断与 GL 过账")
  void percentageRevenueRecognition() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    String approver = loginAs(admin, "prj-pct-approver", Role.ADMIN);
    long companyId = createCompany(admin, "PRV-PCT-CO");
    long receivable = createAccount(admin, companyId, "PCT-AR", "应收账款", "ASSET", "DEBIT");
    long revenue = createAccount(admin, companyId, "PCT-REV", "项目收入", "REVENUE", "CREDIT");
    createMapping(admin, companyId, "PROJECT_REVENUE", receivable, revenue);

    JsonNode project =
        performOk(
            authed(
                json(
                    post("/api/projects"),
                    Map.of(
                        "companyId", companyId,
                        "name", "完工百分比项目",
                        "currency", "CNY",
                        "contractAmount", 1000,
                        "defaultLaborRate", 50,
                        "startDate", LocalDate.now(ZoneOffset.UTC).toString())),
                admin));
    long projectId = project.path("id").asLong();
    performOk(authed(post("/api/projects/" + projectId + "/approve"), approver));
    performOk(authed(post("/api/projects/" + projectId + "/activate"), approver));

    JsonNode withBudget =
        performOk(
            authed(
                json(
                    post("/api/projects/" + projectId + "/budgets"),
                    Map.of("versionNo", "V1", "laborAmount", 500)),
                admin));
    long budgetId = withBudget.path("budgets").get(0).path("id").asLong();
    performOk(authed(post("/api/projects/budgets/" + budgetId + "/approve"), approver));

    // 5 小时 × 50 = 250 成本，预算 500 ⇒ 50% 完工，确认 500 收入
    approveTimesheet(admin, approver, companyId, projectId, 5);
    JsonNode first =
        performOk(authed(post("/api/projects/" + projectId + "/recognize-percentage"), admin));
    assertThat(first.path("actualCost").decimalValue()).isEqualByComparingTo("250.0000");
    assertThat(first.path("revenueRecognized").decimalValue()).isEqualByComparingTo("500.0000");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM project_revenue_recognition WHERE project_id = ?",
                Long.class,
                projectId))
        .isEqualTo(1);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT total_amount FROM finance_journal_entry"
                    + " WHERE source_type = 'PROJECT_PERCENTAGE_REVENUE' AND source_id ="
                    + " (SELECT id FROM project_revenue_recognition WHERE project_id = ?)",
                BigDecimal.class,
                projectId))
        .isEqualByComparingTo("500.0000");

    // 同一成本水平没有新增收入
    mockMvc
        .perform(authed(post("/api/projects/" + projectId + "/recognize-percentage"), admin))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2910));

    // 再 5 小时 ⇒ 成本 500/预算 500 = 100%，累计确认 1000
    approveTimesheet(admin, approver, companyId, projectId, 5);
    JsonNode second =
        performOk(authed(post("/api/projects/" + projectId + "/recognize-percentage"), admin));
    assertThat(second.path("revenueRecognized").decimalValue()).isEqualByComparingTo("1000.0000");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM project_revenue_recognition WHERE project_id = ?",
                Long.class,
                projectId))
        .isEqualTo(2);
  }

  private void approveTimesheet(
      String admin, String approver, long companyId, long projectId, int hours) throws Exception {
    JsonNode timesheet =
        performOk(
            authed(
                json(
                    post("/api/timesheets"),
                    Map.of(
                        "companyId", companyId,
                        "lines", List.of(
                            Map.of(
                                "projectId", projectId,
                                "workDate", LocalDate.now(ZoneOffset.UTC).toString(),
                                "hours", hours)))),
                admin));
    long timesheetId = timesheet.path("id").asLong();
    performOk(authed(post("/api/timesheets/" + timesheetId + "/submit"), admin));
    performOk(authed(post("/api/timesheets/" + timesheetId + "/approve"), approver));
  }

  @Test
  @DisplayName("未设置合同金额的项目不能添加里程碑")
  void contractAmountRequired() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    String approver = loginAs(admin, "prj-rev-approver-2", Role.ADMIN);
    long companyId = createCompany(admin, "PRV-ZERO-CO");
    JsonNode project =
        performOk(
            authed(
                json(
                    post("/api/projects"),
                    Map.of(
                        "companyId", companyId,
                        "name", "无合同项目",
                        "currency", "CNY")),
                admin));
    long projectId = project.path("id").asLong();
    performOk(authed(post("/api/projects/" + projectId + "/approve"), approver));
    performOk(authed(post("/api/projects/" + projectId + "/activate"), approver));
    mockMvc
        .perform(
            authed(
                json(
                    post("/api/projects/" + projectId + "/milestones"),
                    Map.of("name", "首款", "amount", 100)),
                admin))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2907));
  }

  private String loginAs(String adminToken, String username, Role role) throws Exception {
    performOk(
        authed(
            json(
                post("/api/users"),
                Map.of(
                    "username", username,
                    "password", DEFAULT_PASSWORD,
                    "name", "项目收入用例账号",
                    "role", role.name(),
                    "department", "FINANCE")),
            adminToken));
    return login(username, DEFAULT_PASSWORD);
  }

  private long createCompany(String token, String code) throws Exception {
    performOk(
        authed(
            json(
                post("/api/masterdata/companies"),
                Map.of(
                    "code", code, "name", "PRV 公司 " + code, "baseCurrency", "CNY", "country", "CN")),
            token));
    return jdbcTemplate.queryForObject(
        "SELECT id FROM company WHERE code = ?", Long.class, code);
  }

  private long createAccount(
      String token, long companyId, String code, String name, String type, String normalBalance)
      throws Exception {
    JsonNode created =
        performOk(
            authed(
                json(
                    post("/api/masterdata/gl-accounts"),
                    Map.of(
                        "companyId", companyId,
                        "code", code,
                        "name", name,
                        "accountType", type,
                        "normalBalance", normalBalance,
                        "requiresCostCenter", false)),
                token));
    return created.path("id").asLong();
  }

  private void createMapping(
      String token, long companyId, String eventType, long debit, long credit)
      throws Exception {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("companyId", companyId);
    body.put("eventType", eventType);
    body.put("dimension", "");
    body.put("debitAccountId", debit);
    body.put("creditAccountId", credit);
    body.put("validFrom", LocalDate.now().minusYears(1).toString());
    performOk(authed(json(post("/api/masterdata/account-mappings"), body), token));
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
