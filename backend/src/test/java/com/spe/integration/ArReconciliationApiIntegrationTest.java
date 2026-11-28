package com.spe.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

/** AR 子账与 GL 对账（docs/erp/34 FIN-004）。 */
@Transactional
class ArReconciliationApiIntegrationTest extends AbstractIntegrationTest {

  @Autowired private SqlSessionTemplate sqlSessionTemplate;

  private long sourceSeq = 950_000L;

  @Test
  @DisplayName("AR 子账 = 开票 - 收款 - 贷项；与 GL 应收科目勾稽，差异如实呈现")
  void arSubledgerReconcilesWithGl() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    long companyId = createCompany(admin, "AR-CO");
    long ar = account(admin, companyId, "1122", "应收账款", "ASSET", "DEBIT");
    long bank = account(admin, companyId, "1002", "银行存款", "ASSET", "DEBIT");
    long revenue = account(admin, companyId, "6001", "主营业务收入", "REVENUE", "CREDIT");
    mapping(admin, companyId, "SALES_INVOICE", ar, revenue, null);
    mapping(admin, companyId, "CUSTOMER_RECEIPT", bank, ar, null);
    mapping(admin, companyId, "SALES_RETURN", revenue, ar, null);

    LocalDate today = LocalDate.now(ZoneOffset.UTC);
    // 发票 1000 → 收款 400 → 贷项 100，AR 余额 500
    entry(companyId, today, "SALES_INVOICE", 1000, ar, revenue);
    entry(companyId, today, "CUSTOMER_RECEIPT", 400, bank, ar);
    entry(companyId, today, "SALES_RETURN", 100, revenue, ar);
    jdbcTemplate.update(
        "INSERT INTO sales_invoice (invoice_no, company_id, customer_id, order_id, currency,"
            + " status, net_amount, tax_amount, total_amount, base_net_amount, base_tax_amount,"
            + " base_total_amount, paid_amount, issued_at, due_date,"
            + " created_by) VALUES ('AR-INV-1', ?, 1, 1, 'CNY', 'PARTIAL', 1000, 0, 1000, 1000, 0,"
            + " 1000, 400, ?, ?, 1)",
        companyId,
        LocalDateTime.now(ZoneOffset.UTC),
        today.plusDays(30));
    jdbcTemplate.update(
        "INSERT INTO customer_receipt (receipt_no, company_id, customer_id, currency, amount,"
            + " base_amount, bank_base_amount, method, status, received_at, created_by)"
            + " VALUES ('AR-RCP-1', ?, 1, 'CNY', 400, 400, 400, 'BANK', 'POSTED', ?, 1)",
        companyId,
        LocalDateTime.now(ZoneOffset.UTC));
    jdbcTemplate.update(
        "INSERT INTO sales_return (return_no, company_id, customer_id, shipment_id, order_id,"
            + " currency, status, net_amount, tax_amount, total_amount, base_net_amount,"
            + " base_tax_amount, base_total_amount, base_cost_total, credited_at, created_by)"
            + " VALUES ('AR-RET-1', ?, 1, 1, 1, 'CNY', 'CREDITED', 100, 0, 100, 100, 0, 100, 0,"
            + " ?, 1)",
        companyId,
        LocalDateTime.now(ZoneOffset.UTC));

    JsonNode report =
        performOk(
            authed(
                get("/api/finance/reports/ar-reconciliation")
                    .param("companyId", String.valueOf(companyId))
                    .param("asOf", today.toString()),
                admin));
    assertThat(report.path("invoicedTotal").decimalValue()).isEqualByComparingTo("1000");
    assertThat(report.path("receivedTotal").decimalValue()).isEqualByComparingTo("400");
    assertThat(report.path("returnedTotal").decimalValue()).isEqualByComparingTo("100");
    assertThat(report.path("subledgerBalance").decimalValue()).isEqualByComparingTo("500");
    assertThat(report.path("glBalance").decimalValue()).isEqualByComparingTo("500");
    assertThat(report.path("difference").decimalValue()).isEqualByComparingTo("0");
    assertThat(report.path("reconciled").asBoolean()).isTrue();

    // 只有 GL 侧多记 50（未进子账）→ 差异 -50，不抛异常
    entry(companyId, today, "MANUAL", 50, ar, revenue);
    // 直插绕过 MyBatis，清一级缓存避免读回上一轮查询结果
    sqlSessionTemplate.clearCache();
    JsonNode mismatch =
        performOk(
            authed(
                get("/api/finance/reports/ar-reconciliation")
                    .param("companyId", String.valueOf(companyId))
                    .param("asOf", today.toString()),
                admin));
    assertThat(mismatch.path("glBalance").decimalValue()).isEqualByComparingTo("550");
    assertThat(mismatch.path("difference").decimalValue()).isEqualByComparingTo("-50");
    assertThat(mismatch.path("reconciled").asBoolean()).isFalse();
  }

  @Test
  @DisplayName("缺少发票/收款科目映射时返回 2402")
  void missingMappingIsRejected() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    long companyId = createCompany(admin, "AR-NOMAP");
    mockMvc
        .perform(
            authed(
                get("/api/finance/reports/ar-reconciliation")
                    .param("companyId", String.valueOf(companyId)),
                admin))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2402));
  }

  private long createCompany(String token, String code) throws Exception {
    performOk(
        authed(
            json(
                post("/api/masterdata/companies"),
                Map.of("code", code, "name", "AR 公司 " + code, "baseCurrency", "CNY", "country", "CN")),
            token));
    Long id = jdbcTemplate.queryForObject("SELECT id FROM company WHERE code = ?", Long.class, code);
    if (id == null) {
      throw new IllegalStateException("公司不存在");
    }
    return id;
  }

  private long account(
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

  private void mapping(
      String token, long companyId, String eventType, long debit, long credit, Long tax)
      throws Exception {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("companyId", companyId);
    body.put("eventType", eventType);
    body.put("dimension", "");
    body.put("debitAccountId", debit);
    body.put("creditAccountId", credit);
    if (tax != null) {
      body.put("taxAccountId", tax);
    }
    body.put("validFrom", LocalDate.now().minusYears(1).toString());
    performOk(authed(json(post("/api/masterdata/account-mappings"), body), token));
  }

  private void entry(
      long companyId, LocalDate date, String sourceType, long amount, long debit, long credit) {
    jdbcTemplate.update(
        "INSERT INTO finance_journal_entry (doc_no, company_id, entry_date, source_type, source_id,"
            + " currency, description, total_amount, status, created_by, posted_at)"
            + " VALUES (?, ?, ?, ?, ?, 'CNY', 'AR 对账用例', ?, 'POSTED', 1, NOW(3))",
        "AR-" + sourceType + "-" + sourceSeq,
        companyId,
        date,
        sourceType,
        sourceSeq++,
        BigDecimal.valueOf(amount));
    Long entryId = jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    jdbcTemplate.update(
        "INSERT INTO finance_journal_line (entry_id, line_no, account_id, debit, credit, description)"
            + " VALUES (?, 1, ?, ?, 0, '借方')",
        entryId,
        debit,
        BigDecimal.valueOf(amount));
    jdbcTemplate.update(
        "INSERT INTO finance_journal_line (entry_id, line_no, account_id, debit, credit, description)"
            + " VALUES (?, 2, ?, 0, ?, '贷方')",
        entryId,
        credit,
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
