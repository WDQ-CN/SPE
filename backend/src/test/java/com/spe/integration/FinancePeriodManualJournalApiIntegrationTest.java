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

/** E3 财务：手工凭证、红冲、期间关闭与重开（docs/erp/34，FIN-003/FIN-006）。 */
@Transactional
class FinancePeriodManualJournalApiIntegrationTest extends AbstractIntegrationTest {

  @Test
  @DisplayName("手工凭证过账、红冲关联、关账禁过账与 ADMIN 重开")
  void manualJournalReversalAndPeriodClose() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    long companyId = createCompany(admin, "FIN-CO");
    long cash = createAccount(admin, companyId, "FIN-CASH", "库存现金", "ASSET", "DEBIT");
    long rent = createAccount(admin, companyId, "FIN-RENT", "租金费用", "EXPENSE", "DEBIT");
    LocalDate today = LocalDate.now(ZoneOffset.UTC);

    // 总账不设外币折算，手工凭证只允许公司本位币，避免外币金额直接混入 CNY 报表
    mockMvc
        .perform(
            authed(
                json(
                    post("/api/finance/manual-journals"),
                    Map.of(
                        "companyId", companyId,
                        "entryDate", today.toString(),
                        "currency", "USD",
                        "description", "外币凭证",
                        "lines", List.of(
                            Map.of("accountId", rent, "debit", 100, "credit", 0),
                            Map.of("accountId", cash, "debit", 0, "credit", 100)))),
                admin))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2408));

    JsonNode manual =
        performOk(
            authed(
                json(
                    post("/api/finance/manual-journals"),
                    Map.of(
                        "companyId", companyId,
                        "entryDate", today.toString(),
                        "currency", "CNY",
                        "description", "计提本月租金",
                        "reason", "月末调整",
                        "lines", List.of(
                            Map.of("accountId", rent, "debit", 100, "credit", 0),
                            Map.of("accountId", cash, "debit", 0, "credit", 100)))),
                admin));
    long entryId = manual.path("id").asLong();
    assertThat(manual.path("sourceType").asText()).isEqualTo("MANUAL");
    assertThat(manual.path("status").asText()).isEqualTo("POSTED");
    assertThat(manual.path("totalAmount").decimalValue()).isEqualByComparingTo("100.0000");
    assertThat(manual.path("reversedById").isNull()).isTrue();
    assertThat(manual.path("lines").size()).isEqualTo(2);

    JsonNode trialBefore =
        performOk(
            authed(
                get("/api/finance/reports/trial-balance")
                    .param("companyId", String.valueOf(companyId)),
                admin));
    assertThat(trialBefore.path("balanced").asBoolean()).isTrue();
    assertThat(trialBefore.path("totalDebit").decimalValue()).isEqualByComparingTo("100.0000");

    // 红冲：生成反向凭证并回写原凭证 reversedById
    JsonNode reversal =
        performOk(
            authed(
                json(
                    post("/api/finance/journal-entries/" + entryId + "/reverse"),
                    Map.of("reason", "金额录入错误")),
                admin));
    long reversalEntryId = reversal.path("id").asLong();
    assertThat(reversal.path("sourceType").asText()).isEqualTo("MANUAL_REVERSAL");
    assertThat(reversal.path("lines").get(0).path("credit").decimalValue())
        .isEqualByComparingTo("100.0000");
    assertThat(reversal.path("lines").get(1).path("debit").decimalValue())
        .isEqualByComparingTo("100.0000");
    JsonNode original =
        performOk(authed(get("/api/finance/journal-entries/" + entryId), admin));
    assertThat(original.path("reversedById").asLong()).isEqualTo(reversalEntryId);
    mockMvc
        .perform(
            authed(
                json(
                    post("/api/finance/journal-entries/" + entryId + "/reverse"),
                    Map.of("reason", "重复红冲")),
                admin))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2409));
    assertThat(auditCount("MANUAL_JOURNAL_POST")).isEqualTo(1);
    assertThat(auditCount("MANUAL_JOURNAL_REVERSE")).isEqualTo(1);

    JsonNode trialAfter =
        performOk(
            authed(
                get("/api/finance/reports/trial-balance")
                    .param("companyId", String.valueOf(companyId)),
                admin));
    assertThat(trialAfter.path("balanced").asBoolean()).isTrue();
    assertThat(trialAfter.path("totalDebit").decimalValue()).isEqualByComparingTo("200.0000");

    // 关账后同期间禁止手工过账
    JsonNode closed =
        performOk(
            authed(
                post("/api/finance/periods/" + today.getYear() + "/" + today.getMonthValue() + "/close")
                    .param("companyId", String.valueOf(companyId)),
                admin));
    assertThat(closed.path("status").asText()).isEqualTo("CLOSED");
    mockMvc
        .perform(
            authed(
                json(
                    post("/api/finance/manual-journals"),
                    Map.of(
                        "companyId", companyId,
                        "entryDate", today.toString(),
                        "currency", "CNY",
                        "description", "关账后调整",
                        "lines", List.of(
                            Map.of("accountId", rent, "debit", 1, "credit", 0),
                            Map.of("accountId", cash, "debit", 0, "credit", 1)))),
                admin))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2406));

    JsonNode periods =
        performOk(
            authed(
                get("/api/finance/periods")
                    .param("companyId", String.valueOf(companyId))
                    .param("year", String.valueOf(today.getYear())),
                admin));
    assertThat(periods.size()).isEqualTo(12);
    assertThat(periods.get(today.getMonthValue() - 1).path("status").asText()).isEqualTo("CLOSED");

    // MANAGER 不能重开；ADMIN 可重开，重开后可继续过账
    String manager = loginAs(admin, "fin-period-mgr", Role.MANAGER);
    mockMvc
        .perform(
            authed(
                json(
                    post("/api/finance/periods/" + today.getYear() + "/" + today.getMonthValue() + "/reopen")
                        .param("companyId", String.valueOf(companyId)),
                    Map.of("reason", "经理重开")),
                manager))
        .andExpect(status().isForbidden());
    JsonNode reopened =
        performOk(
            authed(
                json(
                    post("/api/finance/periods/" + today.getYear() + "/" + today.getMonthValue() + "/reopen")
                        .param("companyId", String.valueOf(companyId)),
                    Map.of("reason", "调整期补录")),
                admin));
    assertThat(reopened.path("status").asText()).isEqualTo("OPEN");
    performOk(
        authed(
            json(
                post("/api/finance/manual-journals"),
                Map.of(
                    "companyId", companyId,
                    "entryDate", today.toString(),
                    "currency", "CNY",
                    "description", "重开后的调整",
                    "lines", List.of(
                        Map.of("accountId", rent, "debit", 1, "credit", 0),
                        Map.of("accountId", cash, "debit", 0, "credit", 1)))),
            admin));
    assertThat(auditCount("FINANCE_PERIOD_CLOSE")).isEqualTo(1);
    assertThat(auditCount("FINANCE_PERIOD_REOPEN")).isEqualTo(1);
  }

  @Test
  @DisplayName("手工凭证借贷不平衡被拒绝")
  void unbalancedManualJournalRejected() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    long companyId = createCompany(admin, "FIN-UB-CO");
    long cash = createAccount(admin, companyId, "FIN-UB-CASH", "现金", "ASSET", "DEBIT");
    long expense = createAccount(admin, companyId, "FIN-UB-EXP", "费用", "EXPENSE", "DEBIT");
    mockMvc
        .perform(
            authed(
                json(
                    post("/api/finance/manual-journals"),
                    Map.of(
                        "companyId", companyId,
                        "entryDate", LocalDate.now(ZoneOffset.UTC).toString(),
                        "currency", "CNY",
                        "lines", List.of(
                            Map.of("accountId", expense, "debit", 100, "credit", 0),
                            Map.of("accountId", cash, "debit", 0, "credit", 99)))),
                admin))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2401));
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM finance_journal_entry WHERE company_id = ?",
                Long.class,
                companyId))
        .isZero();
  }

  private long createCompany(String token, String code) throws Exception {
    performOk(
        authed(
            json(
                post("/api/masterdata/companies"),
                Map.of(
                    "code", code, "name", "FIN 公司 " + code, "baseCurrency", "CNY", "country", "CN")),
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

  private long auditCount(String action) {
    Long count =
        jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM audit_log WHERE action = ?", Long.class, action);
    return count == null ? 0 : count;
  }

  private String loginAs(String adminToken, String username, Role role) throws Exception {
    performOk(
        authed(
            json(
                post("/api/users"),
                Map.of(
                    "username", username,
                    "password", DEFAULT_PASSWORD,
                    "name", "FIN 用例账号",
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
