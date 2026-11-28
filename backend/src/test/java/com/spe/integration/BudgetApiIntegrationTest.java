package com.spe.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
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

/** E3 预算控制：维护、占用、PR 预检、PO 超预算特批与取消释放（docs/erp/32 P2P-014、34 FIN-013）。 */
@Transactional
class BudgetApiIntegrationTest extends AbstractIntegrationTest {

  @Test
  @DisplayName("预算：PR 预检、PO 占用、超预算 2412/原因 2414、取消释放、关闭后不再控制")
  void budgetLifecycleAndPurchaseCommitment() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    long companyId = createCompany(admin, "BUD-CO");
    long plantId = createPlant(admin, companyId, "BUD-PL");
    long supplierId = createSupplier(admin, "BUD-SUP");
    long itemId = createItem(admin, "BUD-IT");
    String approver = loginAs(admin, "bud-mgr", Role.MANAGER);
    LocalDate today = LocalDate.now(ZoneOffset.UTC);
    int year = today.getYear();
    int month = today.getMonthValue();

    JsonNode budget = createBudget(admin, companyId, null, year, month, 1000);
    assertThat(budget.path("budgetAmount").decimalValue()).isEqualByComparingTo("1000.0000");
    assertThat(budget.path("availableAmount").decimalValue()).isEqualByComparingTo("1000.0000");

    // PR 阶段只做公司级预检：1000 恰好可用，提交成功
    long prOkay = createRequisition(admin, companyId, itemId, 10, 100);
    mockMvc
        .perform(authed(json(post("/api/procurement/requisitions/" + prOkay + "/submit"), Map.of("version", 0)), admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.code").value(0));

    long po1 = createPurchaseOrder(admin, companyId, plantId, supplierId, itemId, 6, 100);
    mockMvc
        .perform(
            authed(
                json(
                    post("/api/procurement/purchase-orders/" + po1 + "/approve"),
                    Map.of("version", 0)),
                approver))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.code").value(0));

    JsonNode afterFirst = budgetList(admin, companyId, year, month);
    assertThat(afterFirst.path("list").get(0).path("committedAmount").decimalValue())
        .isEqualByComparingTo("600.0000");
    assertThat(afterFirst.path("list").get(0).path("availableAmount").decimalValue())
        .isEqualByComparingTo("400.0000");

    long po2 = createPurchaseOrder(admin, companyId, plantId, supplierId, itemId, 5, 100);
    mockMvc
        .perform(
            authed(
                json(
                    post("/api/procurement/purchase-orders/" + po2 + "/approve"),
                    Map.of("version", 0)),
                approver))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2412));
    mockMvc
        .perform(
            authed(
                json(
                    post("/api/procurement/purchase-orders/" + po2 + "/approve"),
                    Map.of("version", 0, "budgetOverride", true)),
                approver))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2414));
    JsonNode approvedWithOverride =
        performOk(
            authed(
                json(
                    post("/api/procurement/purchase-orders/" + po2 + "/approve"),
                    Map.of(
                        "version", 0,
                        "budgetOverride", true,
                        "budgetOverrideReason", "紧急备件，月度预算追加待批")),
                approver));
    assertThat(approvedWithOverride.path("status").asText()).isEqualTo("APPROVED");

    JsonNode afterOverride = budgetList(admin, companyId, year, month);
    assertThat(afterOverride.path("list").get(0).path("committedAmount").decimalValue())
        .isEqualByComparingTo("1100.0000");
    assertThat(afterOverride.path("list").get(0).path("availableAmount").decimalValue())
        .isEqualByComparingTo("-100.0000");
    String approveDetail =
        jdbcTemplate.queryForObject(
            "SELECT detail FROM audit_log WHERE action = 'PURCHASE_ORDER_APPROVE'"
                + " AND target_id = ? ORDER BY id DESC LIMIT 1",
            String.class,
            po2);
    assertThat(approveDetail).contains("budgetOverride").contains("紧急备件");

    // 取消释放 500，占用回到 600
    performOk(
        authed(
            json(
                post("/api/procurement/purchase-orders/" + po2 + "/cancel"),
                Map.of("version", approvedWithOverride.path("version").asInt())),
            admin));
    JsonNode afterCancel = budgetList(admin, companyId, year, month);
    assertThat(afterCancel.path("list").get(0).path("committedAmount").decimalValue())
        .isEqualByComparingTo("600.0000");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT status FROM budget_commitment WHERE source_type = 'PURCHASE_ORDER'"
                    + " AND source_id = ?",
                String.class,
                po2))
        .isEqualTo("RELEASED");

    // PR 超过可用 400：501 金额被阻断
    long prOver = createRequisition(admin, companyId, itemId, 5, 100.2);
    mockMvc
        .perform(authed(json(post("/api/procurement/requisitions/" + prOver + "/submit"), Map.of("version", 0)), admin))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2412));

    // 预算不能调到已占用以下；关闭后新 PO 不再受控制
    long budgetId = budget.path("id").asLong();
    mockMvc
        .perform(
            authed(
                json(
                    put("/api/finance/budgets/" + budgetId),
                    Map.of("amount", 500, "version", budget.path("version").asInt())),
                admin))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2411));
    int currentBudgetVersion =
        budgetList(admin, companyId, year, month).path("list").get(0).path("version").asInt();
    performOk(
        authed(
            json(
                post("/api/finance/budgets/" + budgetId + "/close"),
                Map.of("version", currentBudgetVersion)),
            admin));
    long po3 = createPurchaseOrder(admin, companyId, plantId, supplierId, itemId, 9, 100);
    performOk(
        authed(
            json(
                post("/api/procurement/purchase-orders/" + po3 + "/approve"),
                Map.of("version", 0)),
            approver));
    assertThat(budgetList(admin, companyId, year, month).path("list").get(0).path("status").asText())
        .isEqualTo("CLOSED");
  }

  @Test
  @DisplayName("预算数据范围：PLANT 用户不能维护公司级预算；列表只见本厂与公司级")
  void budgetRespectsPlantScope() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    long companyId = createCompany(admin, "BUD-SCOPE-CO");
    long plantA = createPlant(admin, companyId, "BUD-SCOPE-PA");
    long plantB = createPlant(admin, companyId, "BUD-SCOPE-PB");
    LocalDate today = LocalDate.now(ZoneOffset.UTC);
    int year = today.getYear();
    int month = today.getMonthValue();
    createBudget(admin, companyId, null, year, month, 1000);
    createBudget(admin, companyId, plantA, year, month, 500);
    createBudget(admin, companyId, plantB, year, month, 500);

    String scoped = loginAs(admin, "bud-scope-mgr", Role.MANAGER);
    long scopedId = userIdOf("bud-scope-mgr");
    performOk(
        authed(
            json(
                put("/api/users/" + scopedId + "/data-scope"),
                Map.of(
                    "type", "PLANT", "companyId", companyId, "plantId", plantA, "version", 0)),
            admin));

    mockMvc
        .perform(
            authed(
                json(
                    post("/api/finance/budgets"),
                    Map.of(
                        "companyId", companyId,
                        "fiscalYear", year,
                        "fiscalMonth", month,
                        "amount", 100)),
                scoped))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value(4009));
    mockMvc
        .perform(
            authed(
                json(
                    post("/api/finance/budgets"),
                    Map.of(
                        "companyId", companyId,
                        "plantId", plantB,
                        "fiscalYear", year,
                        "fiscalMonth", month,
                        "amount", 100)),
                scoped))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value(4009));

    JsonNode list = budgetList(scoped, companyId, year, month);
    assertThat(list.path("total").asLong()).isEqualTo(2);
    assertThat(
            java.util.stream.StreamSupport.stream(list.path("list").spliterator(), false)
                .map(row -> row.path("plantId").asLong())
                .toList())
        .containsExactlyInAnyOrder(0L, plantA);
  }

  private JsonNode budgetList(String token, long companyId, int year, int month)
      throws Exception {
    return performOk(
        authed(
            get("/api/finance/budgets")
                .param("companyId", String.valueOf(companyId))
                .param("year", String.valueOf(year))
                .param("month", String.valueOf(month)),
            token));
  }

  private JsonNode createBudget(
      String token, long companyId, Long plantId, int year, int month, int amount)
      throws Exception {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("companyId", companyId);
    if (plantId != null) {
      body.put("plantId", plantId);
    }
    body.put("fiscalYear", year);
    body.put("fiscalMonth", month);
    body.put("amount", amount);
    return performOk(authed(json(post("/api/finance/budgets"), body), token));
  }

  private long createRequisition(
      String token, long companyId, long itemId, int qty, double price) throws Exception {
    JsonNode pr =
        performOk(
            authed(
                json(
                    post("/api/procurement/requisitions"),
                    Map.of(
                        "companyId", companyId,
                        "needDate", LocalDate.now(ZoneOffset.UTC).plusDays(7).toString(),
                        "currency", "CNY",
                        "lines",
                            List.of(
                                Map.of(
                                    "itemId", itemId,
                                    "qty", new BigDecimal(qty),
                                    "uom", "EA",
                                    "estimatedPrice", BigDecimal.valueOf(price))))),
                token));
    return pr.path("id").asLong();
  }

  private long createPurchaseOrder(
      String token,
      long companyId,
      long plantId,
      long supplierId,
      long itemId,
      int qty,
      double price)
      throws Exception {
    JsonNode po =
        performOk(
            authed(
                json(
                    post("/api/procurement/purchase-orders"),
                    Map.of(
                        "companyId", companyId,
                        "supplierId", supplierId,
                        "plantId", plantId,
                        "currency", "CNY",
                        "lines",
                            List.of(
                                Map.of(
                                    "itemId", itemId,
                                    "qty", new BigDecimal(qty),
                                    "uom", "EA",
                                    "price", BigDecimal.valueOf(price))))),
                token));
    return po.path("id").asLong();
  }

  private long createCompany(String token, String code) throws Exception {
    performOk(
        authed(
            json(
                post("/api/masterdata/companies"),
                Map.of(
                    "code", code, "name", "预算公司 " + code, "baseCurrency", "CNY", "country", "CN")),
            token));
    return jdbcTemplate.queryForObject(
        "SELECT id FROM company WHERE code = ?", Long.class, code);
  }

  private long createPlant(String token, long companyId, String code) throws Exception {
    performOk(
        authed(
            json(
                post("/api/masterdata/plants"),
                Map.of("companyId", companyId, "code", code, "name", "预算工厂 " + code)),
            token));
    return jdbcTemplate.queryForObject("SELECT id FROM plant WHERE code = ?", Long.class, code);
  }

  private long createSupplier(String token, String code) throws Exception {
    performOk(
        authed(
            json(
                post("/api/suppliers"),
                Map.of("code", code, "name", "预算供应商 " + code, "category", "电子")),
            token));
    return jdbcTemplate.queryForObject(
        "SELECT id FROM supplier WHERE code = ?", Long.class, code);
  }

  private long createItem(String token, String code) throws Exception {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("code", code);
    body.put("name", "预算物料 " + code);
    body.put("itemType", "RAW");
    body.put("baseUom", "EA");
    body.put("valuationMethod", "AVCO");
    performOk(authed(json(post("/api/masterdata/items"), body), token));
    return jdbcTemplate.queryForObject("SELECT id FROM item WHERE code = ?", Long.class, code);
  }

  private String loginAs(String adminToken, String username, Role role) throws Exception {
    performOk(
        authed(
            json(
                post("/api/users"),
                Map.of(
                    "username", username,
                    "password", DEFAULT_PASSWORD,
                    "name", "预算用例账号",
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
