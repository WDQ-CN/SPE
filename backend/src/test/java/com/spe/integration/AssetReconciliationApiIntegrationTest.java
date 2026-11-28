package com.spe.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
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

/** 固定资产子账与 GL 对账（docs/erp/38 PAH-005）。 */
@Transactional
class AssetReconciliationApiIntegrationTest extends AbstractIntegrationTest {

  @Autowired private SqlSessionTemplate sqlSessionTemplate;

  private long sourceSeq = 960_000L;

  @Test
  @DisplayName("ACTIVE 资产净值 = GL 原值 - 累计折旧；处置资产从子账移除；差异如实呈现")
  void assetSubledgerReconcilesWithGl() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    long companyId = createCompany(admin, "AST-CO");
    long assetAccount = account(admin, companyId, "1601", "固定资产", "ASSET", "DEBIT");
    long accumAccount = account(admin, companyId, "1602", "累计折旧", "ASSET", "CREDIT");
    long cash = account(admin, companyId, "1001", "库存现金", "ASSET", "DEBIT");
    long expense = account(admin, companyId, "6601", "折旧费用", "EXPENSE", "DEBIT");
    mapping(admin, companyId, "ASSET_CAPITALIZATION", assetAccount, cash);
    mapping(admin, companyId, "ASSET_DEPRECIATION", expense, accumAccount);

    LocalDate today = LocalDate.now();
    asset(companyId, "AST-ACTIVE", 1200, 100, "ACTIVE");
    entry(companyId, today, "ASSET_CAPITALIZATION", 1200, assetAccount, cash);
    entry(companyId, today, "ASSET_DEPRECIATION", 100, expense, accumAccount);
    // 已处置资产：原值/累计折旧各 500，先资本化并提足折旧，再处置冲销；净值应为 0 且不影响对账
    asset(companyId, "AST-DISPOSED", 500, 500, "DISPOSED");
    entry(companyId, today, "ASSET_CAPITALIZATION", 500, assetAccount, cash);
    entry(companyId, today, "ASSET_DEPRECIATION", 500, expense, accumAccount);
    entry(companyId, today, "ASSET_DISPOSAL", 500, accumAccount, assetAccount);
    sqlSessionTemplate.clearCache();

    JsonNode report =
        performOk(
            authed(
                get("/api/finance/reports/asset-reconciliation")
                    .param("companyId", String.valueOf(companyId)),
                admin));
    assertThat(report.path("originalCost").decimalValue()).isEqualByComparingTo("1200");
    assertThat(report.path("accumulatedDepreciation").decimalValue()).isEqualByComparingTo("100");
    assertThat(report.path("netBookValue").decimalValue()).isEqualByComparingTo("1100");
    assertThat(report.path("glOriginalCost").decimalValue()).isEqualByComparingTo("1200");
    assertThat(report.path("glAccumulatedDepreciation").decimalValue()).isEqualByComparingTo("100");
    assertThat(report.path("glNetBookValue").decimalValue()).isEqualByComparingTo("1100");
    assertThat(report.path("difference").decimalValue()).isEqualByComparingTo("0");
    assertThat(report.path("reconciled").asBoolean()).isTrue();

    // GL 侧多提 50 折旧 → 净值低 50，差异 +50，不抛异常
    entry(companyId, today, "ASSET_DEPRECIATION", 50, expense, accumAccount);
    sqlSessionTemplate.clearCache();
    JsonNode mismatch =
        performOk(
            authed(
                get("/api/finance/reports/asset-reconciliation")
                    .param("companyId", String.valueOf(companyId)),
                admin));
    assertThat(mismatch.path("glAccumulatedDepreciation").decimalValue())
        .isEqualByComparingTo("150");
    assertThat(mismatch.path("difference").decimalValue()).isEqualByComparingTo("50");
    assertThat(mismatch.path("reconciled").asBoolean()).isFalse();
  }

  @Test
  @DisplayName("缺少资产资本化映射时返回 2402")
  void missingMappingIsRejected() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    long companyId = createCompany(admin, "AST-NOMAP");
    mockMvc
        .perform(
            authed(
                get("/api/finance/reports/asset-reconciliation")
                    .param("companyId", String.valueOf(companyId)),
                admin))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2402));
  }

  private void asset(long companyId, String no, long cost, long accumulated, String status) {
    jdbcTemplate.update(
        "INSERT INTO fixed_asset (asset_no, company_id, category, name, cost,"
            + " useful_life_months, accumulated_depreciation, status, capitalized_at, created_by)"
            + " VALUES (?, ?, 'MACHINE', '对账用例资产', ?, 60, ?, ?, NOW(3), 1)",
        no,
        companyId,
        BigDecimal.valueOf(cost),
        BigDecimal.valueOf(accumulated),
        status);
  }

  private long createCompany(String token, String code) throws Exception {
    performOk(
        authed(
            json(
                post("/api/masterdata/companies"),
                Map.of("code", code, "name", "资产公司 " + code, "baseCurrency", "CNY", "country", "CN")),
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

  private void entry(
      long companyId, LocalDate date, String sourceType, long amount, long debit, long credit) {
    jdbcTemplate.update(
        "INSERT INTO finance_journal_entry (doc_no, company_id, entry_date, source_type, source_id,"
            + " currency, description, total_amount, status, created_by, posted_at)"
            + " VALUES (?, ?, ?, ?, ?, 'CNY', '资产对账用例', ?, 'POSTED', 1, NOW(3))",
        "AST-" + sourceType + "-" + sourceSeq,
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
