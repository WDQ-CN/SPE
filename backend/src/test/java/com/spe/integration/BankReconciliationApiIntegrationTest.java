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
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

/** E3 银行对账：导入、手动/自动匹配、方向/金额守卫、关闭（docs/erp/34 FIN-016）。 */
@Transactional
class BankReconciliationApiIntegrationTest extends AbstractIntegrationTest {

  @Test
  @DisplayName("银行对账：付款/收款匹配、取消、自动匹配、重复与关闭守卫")
  void bankStatementMatching() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    long companyId = createCompany(admin, "BANK-CO");
    LocalDate today = LocalDate.now(ZoneOffset.UTC);
    long paymentId =
        insertPayment(companyId, "PAY-BANK-1", new BigDecimal("100.0000"), today);
    long receiptId =
        insertReceipt(companyId, "RCP-BANK-1", new BigDecimal("50.0000"), today);

    JsonNode statement =
        createStatement(
            admin,
            companyId,
            today,
            List.of(
                Map.of(
                    "txnDate", today.toString(),
                    "direction", "OUT",
                    "amount", 100,
                    "reference", "BANK-OUT-1",
                    "counterparty", "供应商甲"),
                Map.of(
                    "txnDate", today.toString(),
                    "direction", "IN",
                    "amount", 50,
                    "reference", "BANK-IN-1",
                    "counterparty", "客户乙"),
                Map.of(
                    "txnDate", today.toString(),
                    "direction", "OUT",
                    "amount", 100,
                    "reference", "BANK-OUT-2",
                    "counterparty", "供应商甲")));
    long statementId = statement.path("id").asLong();
    long outLine = statement.path("lines").get(0).path("id").asLong();
    long inLine = statement.path("lines").get(1).path("id").asLong();
    long duplicateLine = statement.path("lines").get(2).path("id").asLong();
    assertThat(statement.path("totalIn").decimalValue()).isEqualByComparingTo("50.0000");
    assertThat(statement.path("totalOut").decimalValue()).isEqualByComparingTo("200.0000");
    assertThat(statement.path("unmatchedOut").decimalValue()).isEqualByComparingTo("200.0000");

    // 方向不匹配：IN 行不能匹配付款
    mockMvc
        .perform(
            authed(
                json(
                    post("/api/finance/bank-statements/lines/" + inLine + "/match"),
                    Map.of("targetType", "PAYMENT", "targetId", paymentId)),
                admin))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2433));

    JsonNode matchedOut =
        performOk(
            authed(
                json(
                    post("/api/finance/bank-statements/lines/" + outLine + "/match"),
                    Map.of("targetType", "PAYMENT", "targetId", paymentId)),
                admin));
    assertThat(matchedOut.path("matchedOut").decimalValue()).isEqualByComparingTo("100.0000");
    JsonNode matchedIn =
        performOk(
            authed(
                json(
                    post("/api/finance/bank-statements/lines/" + inLine + "/match"),
                    Map.of("targetType", "RECEIPT", "targetId", receiptId)),
                admin));
    assertThat(matchedIn.path("matchedIn").decimalValue()).isEqualByComparingTo("50.0000");
    assertThat(matchedIn.path("unmatchedOut").decimalValue()).isEqualByComparingTo("100.0000");

    // 同一付款被另一条 100 的流水重复匹配 → 唯一键守卫
    mockMvc
        .perform(
            authed(
                json(
                    post("/api/finance/bank-statements/lines/" + duplicateLine + "/match"),
                    Map.of("targetType", "PAYMENT", "targetId", paymentId)),
                admin))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2433));

    // 取消匹配后自动匹配应重新占用该付款
    performOk(
        authed(post("/api/finance/bank-statements/lines/" + outLine + "/unmatch"), admin));
    JsonNode auto =
        performOk(
            authed(post("/api/finance/bank-statements/" + statementId + "/auto-match"), admin));
    assertThat(auto.path("matchedOut").decimalValue()).isEqualByComparingTo("100.0000");

    // 关闭后不可再匹配
    JsonNode closed =
        performOk(
            authed(
                json(
                    post("/api/finance/bank-statements/" + statementId + "/close"),
                    Map.of("version", auto.path("version").asInt())),
                admin));
    assertThat(closed.path("status").asText()).isEqualTo("CLOSED");
    mockMvc
        .perform(
            authed(
                json(
                    post("/api/finance/bank-statements/lines/" + duplicateLine + "/match"),
                    Map.of("targetType", "PAYMENT", "targetId", paymentId)),
                admin))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2431));

    JsonNode page =
        performOk(
            authed(
                get("/api/finance/bank-statements").param("companyId", String.valueOf(companyId)),
                admin));
    assertThat(page.path("total").asLong()).isEqualTo(1);
  }

  private JsonNode createStatement(
      String token, long companyId, LocalDate date, List<Map<String, Object>> lines)
      throws Exception {
    return performOk(
        authed(
            json(
                post("/api/finance/bank-statements"),
                Map.of(
                    "companyId", companyId,
                    "accountName", "招商银行基本户",
                    "currency", "CNY",
                    "periodStart", date.toString(),
                    "periodEnd", date.toString(),
                    "openingBalance", 1000,
                    "closingBalance", 950,
                    "lines", lines)),
            token));
  }

  private long insertPayment(
      long companyId, String docNo, BigDecimal amount, LocalDate date) {
    jdbcTemplate.update(
        "INSERT INTO payment_request (doc_no, company_id, supplier_id, invoice_id, amount,"
            + " currency, status, requested_by, paid_at, version)"
            + " VALUES (?, ?, 1, 1, ?, 'CNY', 'PAID', 1, ?, 0)",
        docNo,
        companyId,
        amount,
        LocalDateTime.of(date, java.time.LocalTime.NOON));
    return jdbcTemplate.queryForObject(
        "SELECT id FROM payment_request WHERE doc_no = ?", Long.class, docNo);
  }

  private long insertReceipt(
      long companyId, String receiptNo, BigDecimal amount, LocalDate date) {
    jdbcTemplate.update(
        "INSERT INTO customer_receipt (receipt_no, company_id, customer_id, currency, amount,"
            + " method, status, received_at, version, created_by)"
            + " VALUES (?, ?, 1, 'CNY', ?, 'BANK', 'POSTED', ?, 0, 1)",
        receiptNo,
        companyId,
        amount,
        LocalDateTime.of(date, java.time.LocalTime.NOON));
    return jdbcTemplate.queryForObject(
        "SELECT id FROM customer_receipt WHERE receipt_no = ?", Long.class, receiptNo);
  }

  private long createCompany(String token, String code) throws Exception {
    performOk(
        authed(
            json(
                post("/api/masterdata/companies"),
                Map.of(
                    "code", code, "name", "银行公司 " + code, "baseCurrency", "CNY", "country", "CN")),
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
