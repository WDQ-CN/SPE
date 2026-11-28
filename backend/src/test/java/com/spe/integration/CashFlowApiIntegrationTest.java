package com.spe.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

/** 现金流量表（FIN-014）：直接法分类、期初/期末勾稽与导出。 */
@Transactional
class CashFlowApiIntegrationTest extends AbstractIntegrationTest {

  private long sourceSeq = 900_000L;

  @Test
  @DisplayName("直接法：经营/投资/其他分类、期初+净变动=期末，非现金凭证不进入")
  void cashFlowClassifiesCashMovements() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    long companyId = createCompany(admin, "CF-CO");
    long bank = account(admin, companyId, "1002", "银行存款", "ASSET", "DEBIT");
    long ar = account(admin, companyId, "1122", "应收账款", "ASSET", "DEBIT");
    long ap = account(admin, companyId, "2202", "应付账款", "LIABILITY", "CREDIT");
    long revenue = account(admin, companyId, "6001", "营业收入", "REVENUE", "CREDIT");
    long disposalGain = account(admin, companyId, "6111", "处置收益", "REVENUE", "CREDIT");
    mapping(admin, companyId, "CUSTOMER_RECEIPT", bank, ar);
    mapping(admin, companyId, "PAYMENT", ap, bank);
    mapping(admin, companyId, "ASSET_DISPOSAL", bank, disposalGain);

    entry(companyId, "2026-01-01", "CUSTOMER_RECEIPT", 1000, bank, ar);
    entry(companyId, "2026-02-10", "CUSTOMER_RECEIPT", 500, bank, ar);
    entry(companyId, "2026-02-15", "PAYMENT", 200, ap, bank);
    entry(companyId, "2026-03-01", "ASSET_DISPOSAL", 300, bank, disposalGain);
    // 手工现金分录无法自动归类 → OTHER，仍计入净变动以保持勾稽。
    entry(companyId, "2026-03-05", "MANUAL", 50, bank, ar);
    // 非现金凭证：不进入现金流量表。
    entry(companyId, "2026-03-10", "SALES_INVOICE", 999, ar, revenue);
    // 期间外：不进入期间变动。
    entry(companyId, "2026-04-01", "CUSTOMER_RECEIPT", 100, bank, ar);

    JsonNode flow =
        performOk(
            authed(
                get("/api/finance/reports/cash-flow")
                    .param("companyId", String.valueOf(companyId))
                    .param("from", "2026-02-01")
                    .param("to", "2026-03-31"),
                admin));
    assertThat(flow.path("openingBalance").decimalValue()).isEqualByComparingTo("1000");
    assertThat(flow.path("operatingInflow").decimalValue()).isEqualByComparingTo("500");
    assertThat(flow.path("operatingOutflow").decimalValue()).isEqualByComparingTo("200");
    assertThat(flow.path("operatingNet").decimalValue()).isEqualByComparingTo("300");
    assertThat(flow.path("investingInflow").decimalValue()).isEqualByComparingTo("300");
    assertThat(flow.path("investingNet").decimalValue()).isEqualByComparingTo("300");
    assertThat(flow.path("financingNet").decimalValue()).isEqualByComparingTo("0");
    assertThat(flow.path("otherNet").decimalValue()).isEqualByComparingTo("50");
    assertThat(flow.path("netChange").decimalValue()).isEqualByComparingTo("650");
    assertThat(flow.path("closingBalance").decimalValue()).isEqualByComparingTo("1650");
    assertThat(flow.path("reconciled").asBoolean()).isTrue();
    assertThat(flow.path("rows")).hasSize(4);

    MvcResult excel =
        mockMvc
            .perform(
                authed(
                    get("/api/finance/reports/cash-flow/export.xlsx")
                        .param("companyId", String.valueOf(companyId))
                        .param("from", "2026-02-01")
                        .param("to", "2026-03-31"),
                    admin))
            .andExpect(status().isOk())
            .andExpect(
                header()
                    .string(
                        "Content-Type",
                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
            .andReturn();
    assertThat(excel.getResponse().getContentAsByteArray().length).isPositive();
  }

  @Test
  @DisplayName("缺少收付款映射：返回 2402")
  void missingMappingsRejected() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    long companyId = createCompany(admin, "CF-NOMAP");
    mockMvc
        .perform(
            authed(
                get("/api/finance/reports/cash-flow")
                    .param("companyId", String.valueOf(companyId))
                    .param("from", "2026-01-01")
                    .param("to", "2026-01-31"),
                admin))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2402));
  }

  private long createCompany(String token, String code) throws Exception {
    performOk(
        authed(
            json(
                post("/api/masterdata/companies"),
                Map.of("code", code, "name", "CF 公司 " + code, "baseCurrency", "CNY", "country", "CN")),
            token));
    Long id = jdbcTemplate.queryForObject("SELECT id FROM company WHERE code = ?", Long.class, code);
    if (id == null) {
      throw new IllegalStateException("公司不存在：" + code);
    }
    return id;
  }

  private long account(
      String token,
      long companyId,
      String code,
      String name,
      String type,
      String normalBalance)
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

  private void mapping(String token, long companyId, String eventType, long debit, long credit)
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

  /** 直接落一张已过账借方/贷方各一行的凭证（不触发业务事件，专注报表口径）。 */
  private void entry(
      long companyId,
      String date,
      String sourceType,
      long amount,
      long debitAccount,
      long creditAccount) {
    jdbcTemplate.update(
        "INSERT INTO finance_journal_entry (doc_no, company_id, entry_date, source_type, source_id,"
            + " currency, description, total_amount, status, created_by, posted_at)"
            + " VALUES (?, ?, ?, ?, ?, 'CNY', ?, ?, 'POSTED', 1, NOW(3))",
        "CF-" + sourceType + "-" + date,
        companyId,
        LocalDate.parse(date),
        sourceType,
        sourceSeq++,
        "现金流量用例",
        BigDecimal.valueOf(amount));
    Long entryId = jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    jdbcTemplate.update(
        "INSERT INTO finance_journal_line (entry_id, line_no, account_id, debit, credit, description)"
            + " VALUES (?, 1, ?, ?, 0, '借方')",
        entryId,
        debitAccount,
        BigDecimal.valueOf(amount));
    jdbcTemplate.update(
        "INSERT INTO finance_journal_line (entry_id, line_no, account_id, debit, credit, description)"
            + " VALUES (?, 2, ?, 0, ?, '贷方')",
        entryId,
        creditAccount,
        BigDecimal.valueOf(amount));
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
