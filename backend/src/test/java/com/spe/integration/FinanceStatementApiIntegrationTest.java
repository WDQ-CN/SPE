package com.spe.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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

/** E3 财务：资产负债表与利润表（docs/erp/34，FIN-014）。 */
@Transactional
class FinanceStatementApiIntegrationTest extends AbstractIntegrationTest {

  @Test
  @DisplayName("资产负债表按科目类型汇总并与试算平衡勾稽；未结转损益进入权益")
  void balanceSheetReconcilesWithTrialBalance() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    long companyId = createCompany(admin, "STMT-CO");
    long cash = createAccount(admin, companyId, "1001", "库存现金", "ASSET", "DEBIT");
    long payable = createAccount(admin, companyId, "2202", "应付账款", "LIABILITY", "CREDIT");
    long capital = createAccount(admin, companyId, "3001", "实收资本", "EQUITY", "CREDIT");
    long revenue = createAccount(admin, companyId, "6001", "主营业务收入", "REVENUE", "CREDIT");
    long expense = createAccount(admin, companyId, "6601", "管理费用", "EXPENSE", "DEBIT");
    LocalDate today = LocalDate.now(ZoneOffset.UTC);

    postJournal(admin, companyId, today, List.of(
        Map.of("accountId", cash, "debit", 1000, "credit", 0),
        Map.of("accountId", capital, "debit", 0, "credit", 1000)));
    postJournal(admin, companyId, today, List.of(
        Map.of("accountId", cash, "debit", 500, "credit", 0),
        Map.of("accountId", revenue, "debit", 0, "credit", 500)));
    postJournal(admin, companyId, today, List.of(
        Map.of("accountId", expense, "debit", 200, "credit", 0),
        Map.of("accountId", cash, "debit", 0, "credit", 200)));
    postJournal(admin, companyId, today, List.of(
        Map.of("accountId", expense, "debit", 400, "credit", 0),
        Map.of("accountId", payable, "debit", 0, "credit", 400)));

    JsonNode sheet =
        performOk(
            authed(
                get("/api/finance/reports/balance-sheet")
                    .param("companyId", String.valueOf(companyId))
                    .param("asOf", today.toString()),
                admin));
    assertThat(sheet.path("totalAssets").decimalValue()).isEqualByComparingTo("1300");
    assertThat(sheet.path("totalLiabilities").decimalValue()).isEqualByComparingTo("400");
    assertThat(sheet.path("equityAccountTotal").decimalValue()).isEqualByComparingTo("1000");
    assertThat(sheet.path("unclosedProfit").decimalValue()).isEqualByComparingTo("-100");
    assertThat(sheet.path("totalEquity").decimalValue()).isEqualByComparingTo("900");
    assertThat(sheet.path("balanced").asBoolean()).isTrue();
    assertThat(sheet.path("assets").size()).isEqualTo(1);
    assertThat(sheet.path("assets").get(0).path("accountCode").asText()).isEqualTo("1001");
    assertThat(sheet.path("assets").get(0).path("amount").decimalValue())
        .isEqualByComparingTo("1300");
    assertThat(sheet.path("liabilities").get(0).path("amount").decimalValue())
        .isEqualByComparingTo("400");
    assertThat(sheet.path("equity").get(0).path("amount").decimalValue())
        .isEqualByComparingTo("1000");

    JsonNode trial =
        performOk(
            authed(
                get("/api/finance/reports/trial-balance")
                    .param("companyId", String.valueOf(companyId)),
                admin));
    assertThat(trial.path("balanced").asBoolean()).isTrue();
    assertThat(sheet.path("totalAssets").decimalValue())
        .isEqualByComparingTo(
            sheet.path("totalLiabilities").decimalValue().add(sheet.path("totalEquity").decimalValue()));
    assertThat(trial.path("totalDebit").decimalValue())
        .isEqualByComparingTo(trial.path("totalCredit").decimalValue());

    byte[] sheetXlsx =
        mockMvc
            .perform(
                authed(
                    get("/api/finance/reports/balance-sheet/export.xlsx")
                        .param("companyId", String.valueOf(companyId))
                        .param("asOf", today.toString()),
                    admin))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsByteArray();
    assertThat(sheetXlsx.length).isGreaterThan(4);
    assertThat(new String(sheetXlsx, 0, 2, StandardCharsets.ISO_8859_1)).isEqualTo("PK");
  }

  @Test
  @DisplayName("利润表按期间汇总收入/费用；空期间与无发生公司返回零")
  void incomeStatementByPeriod() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    long companyId = createCompany(admin, "STMT-IS-CO");
    long cash = createAccount(admin, companyId, "IS-1001", "现金", "ASSET", "DEBIT");
    long revenue = createAccount(admin, companyId, "IS-6001", "收入", "REVENUE", "CREDIT");
    long expense = createAccount(admin, companyId, "IS-6601", "费用", "EXPENSE", "DEBIT");
    LocalDate today = LocalDate.now(ZoneOffset.UTC);

    postJournal(admin, companyId, today, List.of(
        Map.of("accountId", cash, "debit", 500, "credit", 0),
        Map.of("accountId", revenue, "debit", 0, "credit", 500)));
    postJournal(admin, companyId, today, List.of(
        Map.of("accountId", expense, "debit", 200, "credit", 0),
        Map.of("accountId", cash, "debit", 0, "credit", 200)));

    JsonNode statement =
        performOk(
            authed(
                get("/api/finance/reports/income-statement")
                    .param("companyId", String.valueOf(companyId))
                    .param("from", today.withDayOfMonth(1).toString())
                    .param("to", today.toString()),
                admin));
    assertThat(statement.path("totalRevenue").decimalValue()).isEqualByComparingTo("500");
    assertThat(statement.path("totalExpense").decimalValue()).isEqualByComparingTo("200");
    assertThat(statement.path("netProfit").decimalValue()).isEqualByComparingTo("300");
    assertThat(statement.path("revenue").get(0).path("accountCode").asText()).isEqualTo("IS-6001");
    assertThat(statement.path("expenses").get(0).path("accountCode").asText()).isEqualTo("IS-6601");

    JsonNode future =
        performOk(
            authed(
                get("/api/finance/reports/income-statement")
                    .param("companyId", String.valueOf(companyId))
                    .param("from", today.plusDays(1).toString())
                    .param("to", today.plusDays(30).toString()),
                admin));
    assertThat(future.path("totalRevenue").decimalValue()).isEqualByComparingTo("0");
    assertThat(future.path("totalExpense").decimalValue()).isEqualByComparingTo("0");
    assertThat(future.path("netProfit").decimalValue()).isEqualByComparingTo("0");
    assertThat(future.path("revenue").size()).isZero();

    long otherCompany = createCompany(admin, "STMT-IS-OTHER");
    JsonNode emptySheet =
        performOk(
            authed(
                get("/api/finance/reports/balance-sheet")
                    .param("companyId", String.valueOf(otherCompany)),
                admin));
    assertThat(emptySheet.path("totalAssets").decimalValue()).isEqualByComparingTo("0");
    assertThat(emptySheet.path("totalEquity").decimalValue()).isEqualByComparingTo("0");
    assertThat(emptySheet.path("balanced").asBoolean()).isTrue();
    JsonNode emptyIncome =
        performOk(
            authed(
                get("/api/finance/reports/income-statement")
                    .param("companyId", String.valueOf(otherCompany)),
                admin));
    assertThat(emptyIncome.path("netProfit").decimalValue()).isEqualByComparingTo("0");
  }

  @Test
  @DisplayName("不存在的公司返回 2101；未登录 401")
  void unknownCompanyRejected() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    mockMvc
        .perform(authed(get("/api/finance/reports/balance-sheet").param("companyId", "99999999"), admin))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2101));
    mockMvc
        .perform(get("/api/finance/reports/income-statement").param("companyId", "1"))
        .andExpect(status().isUnauthorized());
  }

  private void postJournal(
      String token, long companyId, LocalDate entryDate, List<Map<String, Object>> lines)
      throws Exception {
    performOk(
        authed(
            json(
                post("/api/finance/manual-journals"),
                Map.of(
                    "companyId", companyId,
                    "entryDate", entryDate.toString(),
                    "currency", "CNY",
                    "description", "报表用例",
                    "lines", lines)),
            token));
  }

  private long createCompany(String token, String code) throws Exception {
    performOk(
        authed(
            json(
                post("/api/masterdata/companies"),
                Map.of(
                    "code", code, "name", "报表公司 " + code, "baseCurrency", "CNY", "country", "CN")),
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
