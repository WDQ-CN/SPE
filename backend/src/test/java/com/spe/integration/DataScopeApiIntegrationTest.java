package com.spe.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.spe.context.system.api.Role;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

/** E6 行级数据范围：用户授权、报表与导出、周期调度的服务端强制（docs/erp/41 SEC-003）。 */
@Transactional
class DataScopeApiIntegrationTest extends AbstractIntegrationTest {

  @Test
  @DisplayName("公司范围用户只能运行/查看本公司报表与调度；导出同样受限；管理员恒为全部")
  void companyScopeRestrictsReportsAndExports() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    long companyA = createCompany(admin, "DS-CO-A");
    long companyB = createCompany(admin, "DS-CO-B");

    String scoped = loginAs(admin, "ds-manager", Role.MANAGER);
    long scopedId = userIdOf("ds-manager");
    assertThat(scopeOf(scopedId)).isEqualTo("ALL");

    JsonNode updated =
        performOk(
            authed(
                json(
                    put("/api/users/" + scopedId + "/data-scope"),
                    Map.of("type", "COMPANY", "companyId", companyA, "version", 0)),
                admin));
    assertThat(updated.path("dataScope").asText()).isEqualTo("COMPANY");
    assertThat(updated.path("dataCompanyId").asLong()).isEqualTo(companyA);
    assertThat(updated.path("version").asInt()).isEqualTo(1);

    // 组合守卫、管理员保护与版本守卫
    mockMvc
        .perform(
            authed(
                json(
                    put("/api/users/" + scopedId + "/data-scope"),
                    Map.of(
                        "type", "COMPANY",
                        "companyId", companyA,
                        "plantId", 1,
                        "version", 1)),
                admin))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2001));
    mockMvc
        .perform(
            authed(
                json(
                    put("/api/users/" + scopedId + "/data-scope"),
                    Map.of("type", "PLANT", "companyId", companyA, "version", 1)),
                admin))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2001));
    long adminId = userIdOf(ADMIN_USERNAME);
    mockMvc
        .perform(
            authed(
                json(
                    put("/api/users/" + adminId + "/data-scope"),
                    Map.of("type", "COMPANY", "companyId", companyA, "version", versionOf(adminId))),
                admin))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2001));
    mockMvc
        .perform(
            authed(
                json(
                    put("/api/users/" + scopedId + "/data-scope"),
                    Map.of("type", "COMPANY", "companyId", companyA, "version", 0)),
                admin))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value(3001));

    JsonNode runA =
        performOk(
            authed(
                json(
                    post("/api/reports/INVENTORY_STOCK/runs"),
                    Map.of("companyId", companyA)),
                admin));
    JsonNode runB =
        performOk(
            authed(
                json(
                    post("/api/reports/INVENTORY_STOCK/runs"),
                    Map.of("companyId", companyB)),
                admin));

    mockMvc
        .perform(
            authed(
                json(
                    post("/api/reports/INVENTORY_STOCK/runs"),
                    Map.of("companyId", companyB)),
                scoped))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value(4009));
    mockMvc
        .perform(authed(get("/api/reports/runs").param("companyId", String.valueOf(companyB)), scoped))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value(4009));

    JsonNode scopedRuns = performOk(authed(get("/api/reports/runs"), scoped));
    assertThat(scopedRuns.path("total").asLong()).isEqualTo(1);
    assertThat(scopedRuns.path("list").get(0).path("companyId").asLong()).isEqualTo(companyA);

    mockMvc
        .perform(authed(get("/api/reports/runs/" + runB.path("id").asLong()), scoped))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value(4009));
    mockMvc
        .perform(
            authed(get("/api/reports/runs/" + runB.path("id").asLong() + "/download"), scoped))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value(4009));
    mockMvc
        .perform(
            authed(get("/api/reports/runs/" + runB.path("id").asLong() + "/export.xlsx"), scoped))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value(4009));
    assertThat(
            performOk(
                authed(get("/api/reports/runs/" + runA.path("id").asLong()), scoped))
                .path("companyId")
                .asLong())
        .isEqualTo(companyA);

    JsonNode scheduleB =
        performOk(
            authed(
                json(
                    post("/api/reports/schedules"),
                    Map.of(
                        "companyId", companyB,
                        "code", "INVENTORY_STOCK",
                        "cronExpression", "0 0 3 * * *",
                        "offsetDays", 0)),
                admin));
    JsonNode scopedSchedules =
        performOk(authed(get("/api/reports/schedules"), scoped));
    assertThat(scopedSchedules.size()).isZero();
    mockMvc
        .perform(
            authed(
                get("/api/reports/schedules").param("companyId", String.valueOf(companyB)),
                scoped))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value(4009));
    mockMvc
        .perform(
            authed(
                json(
                    post("/api/reports/schedules"),
                    Map.of(
                        "companyId", companyB,
                        "code", "INVENTORY_STOCK",
                        "cronExpression", "0 0 4 * * *",
                        "offsetDays", 0)),
                scoped))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value(4009));
    long scheduleId = scheduleB.path("id").asLong();
    mockMvc
        .perform(authed(post("/api/reports/schedules/" + scheduleId + "/disable"), scoped))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value(4009));
    mockMvc
        .perform(authed(delete("/api/reports/schedules/" + scheduleId), scoped))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value(4009));

    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM audit_log WHERE action = 'USER_DATA_SCOPE_UPDATE'"
                    + " AND target_id = ?",
                Long.class,
                scopedId))
        .isEqualTo(1);
    String detail =
        jdbcTemplate.queryForObject(
            "SELECT detail FROM audit_log WHERE action = 'USER_DATA_SCOPE_UPDATE'"
                + " AND target_id = ? ORDER BY id DESC LIMIT 1",
            String.class,
            scopedId);
    assertThat(detail).contains("dataScope").contains("COMPANY");
  }

  @Test
  @DisplayName("采购订单按公司/工厂范围过滤与阻断；列表强制收敛；工厂范围用户只能建本厂订单")
  void procurementOrdersRespectCompanyAndPlantScope() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    long companyA = createCompany(admin, "DS2-CO-A");
    long companyB = createCompany(admin, "DS2-CO-B");
    long plantA1 = createPlant(admin, companyA, "DS2-PL-A1");
    long plantA2 = createPlant(admin, companyA, "DS2-PL-A2");
    long plantB = createPlant(admin, companyB, "DS2-PL-B");
    long supplier = createSupplier(admin, "DS2-SUP");
    long item = createItem(admin, "DS2-IT");

    long poA1 = createPo(admin, companyA, plantA1, supplier, item);
    long poA2 = createPo(admin, companyA, plantA2, supplier, item);
    long poB = createPo(admin, companyB, plantB, supplier, item);

    String companyScoped = loginAs(admin, "ds2-company", Role.MANAGER);
    long companyScopedId = userIdOf("ds2-company");
    performOk(
        authed(
            json(
                put("/api/users/" + companyScopedId + "/data-scope"),
                Map.of("type", "COMPANY", "companyId", companyA, "version", 0)),
            admin));
    JsonNode companyList = performOk(authed(get("/api/procurement/purchase-orders"), companyScoped));
    assertThat(companyList.path("total").asLong()).isEqualTo(2);
    mockMvc
        .perform(
            authed(
                get("/api/procurement/purchase-orders")
                    .param("companyId", String.valueOf(companyB)),
                companyScoped))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value(4009));
    mockMvc
        .perform(authed(get("/api/procurement/purchase-orders/" + poB), companyScoped))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value(4009));
    mockMvc
        .perform(
            authed(
                json(post("/api/procurement/purchase-orders/" + poB + "/cancel"), Map.of("version", 0)),
                companyScoped))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value(4009));
    mockMvc
        .perform(authed(get("/api/procurement/purchase-orders/" + poA1), companyScoped))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.id").value(poA1));

    String plantScoped = loginAs(admin, "ds2-plant", Role.MANAGER);
    long plantScopedId = userIdOf("ds2-plant");
    performOk(
        authed(
            json(
                put("/api/users/" + plantScopedId + "/data-scope"),
                Map.of(
                    "type", "PLANT",
                    "companyId", companyA,
                    "plantId", plantA1,
                    "version", 0)),
            admin));
    JsonNode plantList = performOk(authed(get("/api/procurement/purchase-orders"), plantScoped));
    assertThat(plantList.path("total").asLong()).isEqualTo(1);
    assertThat(plantList.path("list").get(0).path("id").asLong()).isEqualTo(poA1);
    mockMvc
        .perform(authed(get("/api/procurement/purchase-orders/" + poA2), plantScoped))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value(4009));
    mockMvc
        .perform(
            authed(
                json(
                    post("/api/procurement/purchase-orders"),
                    Map.of(
                        "companyId", companyA,
                        "supplierId", supplier,
                        "plantId", plantA2,
                        "currency", "CNY",
                        "lines", java.util.List.of(
                            Map.of("itemId", item, "qty", 1, "uom", "EA", "price", 10)))),
                plantScoped))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value(4009));
    JsonNode created =
        performOk(
            authed(
                json(
                    post("/api/procurement/purchase-orders"),
                    Map.of(
                        "companyId", companyA,
                        "supplierId", supplier,
                        "plantId", plantA1,
                        "currency", "CNY",
                        "lines", java.util.List.of(
                            Map.of("itemId", item, "qty", 1, "uom", "EA", "price", 10)))),
                plantScoped));
    assertThat(created.path("plantId").asLong()).isEqualTo(plantA1);
  }

  @Test
  @DisplayName("销售订单按公司范围过滤；列表/详情/创建/取消越权 4009")
  void salesOrdersRespectCompanyScope() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    long companyA = createCompany(admin, "DS3-CO-A");
    long companyB = createCompany(admin, "DS3-CO-B");
    long customerA = createCustomer(admin, "DS3-CUS-A");
    long customerB = createCustomer(admin, "DS3-CUS-B");
    long item = createItem(admin, "DS3-IT");

    long orderA = createSalesOrder(admin, companyA, customerA, item);
    long orderB = createSalesOrder(admin, companyB, customerB, item);

    String scoped = loginAs(admin, "ds3-manager", Role.MANAGER);
    long scopedId = userIdOf("ds3-manager");
    performOk(
        authed(
            json(
                put("/api/users/" + scopedId + "/data-scope"),
                Map.of("type", "COMPANY", "companyId", companyA, "version", 0)),
            admin));

    JsonNode list = performOk(authed(get("/api/sales/orders"), scoped));
    assertThat(list.path("total").asLong()).isEqualTo(1);
    assertThat(list.path("list").get(0).path("id").asLong()).isEqualTo(orderA);
    mockMvc
        .perform(authed(get("/api/sales/orders").param("companyId", String.valueOf(companyB)), scoped))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value(4009));
    mockMvc
        .perform(authed(get("/api/sales/orders/" + orderB), scoped))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value(4009));
    mockMvc
        .perform(authed(post("/api/sales/orders/" + orderB + "/cancel"), scoped))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value(4009));
    mockMvc
        .perform(
            authed(
                json(
                    post("/api/sales/orders"),
                    Map.of(
                        "companyId", companyB,
                        "customerId", customerB,
                        "currency", "CNY",
                        "lines", java.util.List.of(
                            Map.of("itemId", item, "qty", 1, "uom", "EA", "unitPrice", 10)))),
                scoped))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value(4009));
    mockMvc
        .perform(authed(get("/api/sales/orders/" + orderA), scoped))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.id").value(orderA));
    mockMvc
        .perform(authed(get("/api/sales/orders/" + orderB + "/price-check"), scoped))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value(4009));
  }

  @Test
  @DisplayName("财务凭证/报表/期间按公司范围强制；跨公司读写 4009，本公司正常")
  void financeRespectsCompanyScope() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    long companyA = createCompany(admin, "DS4-CO-A");
    long companyB = createCompany(admin, "DS4-CO-B");
    long cashA = createAccount(admin, companyA, "DS4-1001", "现金", "ASSET", "DEBIT");
    long capitalA = createAccount(admin, companyA, "DS4-3001", "实收资本", "EQUITY", "CREDIT");
    long cashB = createAccount(admin, companyB, "DS4-1001", "现金", "ASSET", "DEBIT");
    long capitalB = createAccount(admin, companyB, "DS4-3001", "实收资本", "EQUITY", "CREDIT");
    LocalDate today = LocalDate.now(ZoneOffset.UTC);
    long entryA = postManualJournal(admin, companyA, today, cashA, capitalA);
    long entryB = postManualJournal(admin, companyB, today, cashB, capitalB);

    String scoped = loginAs(admin, "ds4-manager", Role.MANAGER);
    long scopedId = userIdOf("ds4-manager");
    performOk(
        authed(
            json(
                put("/api/users/" + scopedId + "/data-scope"),
                Map.of("type", "COMPANY", "companyId", companyA, "version", 0)),
            admin));

    JsonNode list = performOk(authed(get("/api/finance/journal-entries"), scoped));
    assertThat(list.path("total").asLong()).isEqualTo(1);
    assertThat(list.path("list").get(0).path("id").asLong()).isEqualTo(entryA);

    assertScopeDenied(
        get("/api/finance/journal-entries").param("companyId", String.valueOf(companyB)), scoped);
    assertScopeDenied(get("/api/finance/journal-entries/" + entryB), scoped);
    assertScopeDenied(
        json(
            post("/api/finance/journal-entries/" + entryB + "/reverse"),
            Map.of("reason", "越权红冲")),
        scoped);
    assertScopeDenied(
        get("/api/finance/reports/trial-balance").param("companyId", String.valueOf(companyB)),
        scoped);
    assertScopeDenied(
        get("/api/finance/reports/balance-sheet").param("companyId", String.valueOf(companyB)),
        scoped);
    assertScopeDenied(
        get("/api/finance/reports/income-statement").param("companyId", String.valueOf(companyB)),
        scoped);
    assertScopeDenied(
        get("/api/finance/reports/balance-sheet/export.xlsx")
            .param("companyId", String.valueOf(companyB)),
        scoped);
    assertScopeDenied(
        get("/api/finance/periods")
            .param("companyId", String.valueOf(companyB))
            .param("year", String.valueOf(today.getYear())),
        scoped);
    assertScopeDenied(
        post("/api/finance/periods/" + today.getYear() + "/" + today.getMonthValue() + "/close")
            .param("companyId", String.valueOf(companyB)),
        scoped);
    assertScopeDenied(
        json(
            post("/api/finance/manual-journals"),
            Map.of(
                "companyId", companyB,
                "entryDate", today.toString(),
                "currency", "CNY",
                "description", "越权凭证",
                "lines",
                    java.util.List.of(
                        Map.of("accountId", cashB, "debit", 10, "credit", 0),
                        Map.of("accountId", capitalB, "debit", 0, "credit", 10)))),
        scoped);

    mockMvc
        .perform(
            authed(
                get("/api/finance/reports/trial-balance")
                    .param("companyId", String.valueOf(companyA)),
                scoped))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.balanced").value(true));
    mockMvc
        .perform(authed(get("/api/finance/journal-entries/" + entryA), scoped))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.id").value(entryA));
  }

  @Test
  @DisplayName("合同/价格库与入站 Webhook 管理按公司范围强制；跨公司读写 4009")
  void contractsAndInboundRespectCompanyScope() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    long companyA = createCompany(admin, "DS5-CO-A");
    long companyB = createCompany(admin, "DS5-CO-B");
    long supplier = createSupplier(admin, "DS5-SUP");
    LocalDate today = LocalDate.now(ZoneOffset.UTC);
    long itemB = createItem(admin, "DS5-IT-B");

    long contractB =
        createContract(admin, companyB, supplier, itemB, today, "DS5-CT-B");
    performOk(
        authed(
            json(
                post("/api/integrations/inbound-sources"),
                Map.of("companyId", companyB, "source", "DS5-B", "secret", "ds5-secret-b-1234567890")),
            admin));

    String scoped = loginAs(admin, "ds5-manager", Role.MANAGER);
    long scopedId = userIdOf("ds5-manager");
    performOk(
        authed(
            json(
                put("/api/users/" + scopedId + "/data-scope"),
                Map.of("type", "COMPANY", "companyId", companyA, "version", 0)),
            admin));

    JsonNode contracts = performOk(authed(get("/api/procurement/contracts"), scoped));
    assertThat(contracts.path("total").asLong()).isZero();
    assertScopeDenied(
        get("/api/procurement/contracts").param("companyId", String.valueOf(companyB)), scoped);
    assertScopeDenied(get("/api/procurement/contracts/" + contractB), scoped);
    assertScopeDenied(get("/api/procurement/contracts/" + contractB + "/consumption"), scoped);
    assertScopeDenied(
        json(
            post("/api/procurement/contracts"),
            Map.of(
                "companyId", companyB,
                "supplierId", supplier,
                "title", "越权合同",
                "currency", "CNY",
                "validFrom", today.toString(),
                "validTo", today.plusDays(10).toString(),
                "lines",
                    java.util.List.of(
                        Map.of("itemId", itemB, "uom", "EA", "price", 10)))),
        scoped);
    assertScopeDenied(post("/api/procurement/contracts/" + contractB + "/terminate"), scoped);
    JsonNode sourcesA =
        performOk(
            authed(
                get("/api/integrations/inbound-sources")
                    .param("companyId", String.valueOf(companyA)),
                scoped));
    assertThat(sourcesA.path("total").asLong()).isZero();
    assertScopeDenied(
        get("/api/integrations/inbound-sources").param("companyId", String.valueOf(companyB)),
        scoped);
    assertScopeDenied(
        json(
            post("/api/integrations/inbound-sources"),
            Map.of(
                "companyId", companyB, "source", "DS5-X", "secret", "ds5-secret-x-1234567890")),
        scoped);
    long sourceB =
        jdbcTemplate.queryForObject(
            "SELECT id FROM inbound_webhook_source WHERE source = 'DS5-B'", Long.class);
    assertScopeDenied(
        json(
            put("/api/integrations/inbound-sources/" + sourceB + "/status"),
            Map.of("status", "DISABLED", "version", 0)),
        scoped);
    assertScopeDenied(
        get("/api/integrations/inbound-events").param("sourceId", String.valueOf(sourceB)),
        scoped);
  }

  private long createContract(
      String token,
      long companyId,
      long supplierId,
      long itemId,
      LocalDate today,
      String title)
      throws Exception {
    return performOk(
            authed(
                json(
                    post("/api/procurement/contracts"),
                    Map.of(
                        "companyId", companyId,
                        "supplierId", supplierId,
                        "title", title,
                        "currency", "CNY",
                        "validFrom", today.toString(),
                        "validTo", today.plusDays(30).toString(),
                        "lines",
                            java.util.List.of(
                                Map.of("itemId", itemId, "uom", "EA", "price", 10)))),
                token))
        .path("id")
        .asLong();
  }

  @Test
  @DisplayName("项目/资产/工单/MRP/预测按公司或工厂范围强制；跨公司读写 4009")
  void manufacturingAndProjectRespectScope() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    long companyA = createCompany(admin, "DS6-CO-A");
    long companyB = createCompany(admin, "DS6-CO-B");
    long plantA = createPlant(admin, companyA, "DS6-PL-A");
    long plantB = createPlant(admin, companyB, "DS6-PL-B");
    long itemB = createItem(admin, "DS6-IT-B");
    long component = createItem(admin, "DS6-CMP");
    LocalDate today = LocalDate.now(ZoneOffset.UTC);

    long projectA = createProject(admin, companyA, "DS6-PRJ-A");
    long projectB = createProject(admin, companyB, "DS6-PRJ-B");
    long assetA = createAsset(admin, companyA, "DS6-AST-A");
    long assetB = createAsset(admin, companyB, "DS6-AST-B");
    long bomB = createBom(admin, companyB, itemB, component);
    long workOrderB = createWorkOrder(admin, companyB, plantB, itemB, bomB);
    long workCenterB = createWorkCenter(admin, companyB, plantB, "DS6-WC-B");
    long routingB = createRouting(admin, companyB, itemB, workCenterB);

    String scoped = loginAs(admin, "ds6-manager", Role.MANAGER);
    long scopedId = userIdOf("ds6-manager");
    performOk(
        authed(
            json(
                put("/api/users/" + scopedId + "/data-scope"),
                Map.of("type", "COMPANY", "companyId", companyA, "version", 0)),
            admin));

    JsonNode projects = performOk(authed(get("/api/projects"), scoped));
    assertThat(projects.path("total").asLong()).isEqualTo(1);
    assertScopeDenied(get("/api/projects/" + projectB), scoped);
    assertScopeDenied(get("/api/projects").param("companyId", String.valueOf(companyB)), scoped);
    assertScopeDenied(
        json(
            post("/api/projects"),
            Map.of(
                "companyId", companyB,
                "name", "越权项目",
                "currency", "CNY",
                "startDate", today.toString())),
        scoped);
    assertScopeDenied(post("/api/projects/" + projectB + "/close"), scoped);
    mockMvc
        .perform(authed(get("/api/projects/" + projectA), scoped))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.id").value(projectA));

    JsonNode assets = performOk(authed(get("/api/assets"), scoped));
    assertThat(assets.path("total").asLong()).isEqualTo(1);
    assertScopeDenied(get("/api/assets/" + assetB), scoped);
    assertScopeDenied(get("/api/assets").param("companyId", String.valueOf(companyB)), scoped);
    assertScopeDenied(
        json(post("/api/assets/" + assetB + "/dispose"), Map.of("proceeds", 10)), scoped);
    mockMvc
        .perform(authed(get("/api/assets/" + assetA), scoped))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.id").value(assetA));

    JsonNode workOrders = performOk(authed(get("/api/manufacturing/work-orders"), scoped));
    assertThat(workOrders.path("total").asLong()).isZero();
    assertScopeDenied(get("/api/manufacturing/work-orders/" + workOrderB), scoped);
    assertScopeDenied(
        json(
            post("/api/manufacturing/work-orders"),
            Map.of(
                "companyId", companyB,
                "plantId", plantB,
                "itemId", itemB,
                "bomId", bomB,
                "qty", 1)),
        scoped);
    assertScopeDenied(post("/api/manufacturing/work-orders/" + workOrderB + "/release"), scoped);

    assertScopeDenied(get("/api/manufacturing/boms/" + bomB), scoped);
    assertScopeDenied(
        json(
            post("/api/manufacturing/boms"),
            Map.of(
                "companyId", companyB,
                "itemId", itemB,
                "version", "V2",
                "lines", java.util.List.of(
                    Map.of("componentItemId", component, "qty", 1, "uom", "EA")))),
        scoped);
    assertScopeDenied(
        get("/api/manufacturing/work-centers")
            .param("companyId", String.valueOf(companyB))
            .param("plantId", String.valueOf(plantB)),
        scoped);
    assertScopeDenied(
        json(
            post("/api/manufacturing/work-centers"),
            Map.of(
                "companyId", companyB,
                "plantId", plantB,
                "code", "DS6-WC-X",
                "name", "越权工作中心",
                "capacityPerDay", 8,
                "hourlyRate", 10)),
        scoped);
    assertScopeDenied(
        json(
            put("/api/manufacturing/work-centers/" + workCenterB),
            Map.of(
                "code", "DS6-WC-B",
                "name", "越权修改",
                "capacityPerDay", 8,
                "hourlyRate", 10,
                "version", 0)),
        scoped);
    assertScopeDenied(get("/api/manufacturing/routings/" + routingB), scoped);
    assertScopeDenied(
        json(
            post("/api/manufacturing/routings"),
            Map.of(
                "companyId", companyB,
                "itemId", itemB,
                "version", "V2",
                "operations", java.util.List.of(
                    Map.of(
                        "opNo", 10,
                        "name", "越权工序",
                        "workCenterId", workCenterB,
                        "setupMinutes", 1,
                        "runMinutesPerUnit", 1)))),
        scoped);
    assertScopeDenied(
        post("/api/manufacturing/routings/" + routingB + "/activate"), scoped);

    assertScopeDenied(
        json(
            post("/api/manufacturing/mrp/runs"),
            Map.of("companyId", companyB, "plantId", plantB)),
        scoped);
    assertScopeDenied(
        json(
            put("/api/manufacturing/forecasts"),
            Map.of("companyId", companyB, "itemId", itemB, "period", "2026-11", "qty", 10)),
        scoped);
    assertScopeDenied(
        get("/api/manufacturing/forecasts")
            .param("companyId", String.valueOf(companyB))
            .param("period", "2026-11"),
        scoped);
    assertScopeDenied(
        get("/api/manufacturing/sop")
            .param("companyId", String.valueOf(companyB))
            .param("period", "2026-11"),
        scoped);
    assertThat(plantA).isPositive();
  }

  @Test
  @DisplayName("资产按工厂范围过滤；PLANT 用户看不到/处置/维修/转移他厂资产")
  void assetPlantScope() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    long company = createCompany(admin, "DS7-CO");
    long plant1 = createPlant(admin, company, "DS7-PL-1");
    long plant2 = createPlant(admin, company, "DS7-PL-2");
    long asset1 = createAsset(admin, company, plant1, "DS7-AST-1");
    long asset2 = createAsset(admin, company, plant2, "DS7-AST-2");
    long companyAsset = createAsset(admin, company, null, "DS7-AST-CO");

    String scoped = loginAs(admin, "ds7-plant", Role.MANAGER);
    long scopedId = userIdOf("ds7-plant");
    performOk(
        authed(
            json(
                put("/api/users/" + scopedId + "/data-scope"),
                Map.of(
                    "type", "PLANT",
                    "companyId", company,
                    "plantId", plant1,
                    "version", 0)),
            admin));

    JsonNode assets = performOk(authed(get("/api/assets"), scoped));
    assertThat(assets.path("total").asLong()).isEqualTo(2);
    assertScopeDenied(get("/api/assets/" + asset2), scoped);
    assertScopeDenied(
        json(post("/api/assets/" + asset2 + "/dispose"), Map.of("proceeds", 10)), scoped);
    assertScopeDenied(
        json(
            post("/api/assets/" + asset2 + "/maintenance"),
            Map.of("maintenanceType", "PLANNED", "description", "越权维修")),
        scoped);
    assertScopeDenied(
        json(
            post("/api/assets/" + asset1 + "/transfer"),
            Map.of("toPlantId", plant2)),
        scoped);
    mockMvc
        .perform(authed(get("/api/assets/" + asset1), scoped))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.id").value(asset1));
    mockMvc
        .perform(authed(get("/api/assets/" + companyAsset), scoped))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.id").value(companyAsset));
  }

  @Test
  @DisplayName("库存余额/移动/估值/批次按公司范围强制；仓库范围估值越权 4009")
  void inventoryRespectsScope() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    long companyA = createCompany(admin, "DS8-CO-A");
    long companyB = createCompany(admin, "DS8-CO-B");
    long plantA = createPlant(admin, companyA, "DS8-PL-A");
    long warehouseA = createWarehouse(admin, plantA, "DS8-WH-A");

    String scoped = loginAs(admin, "ds8-manager", Role.MANAGER);
    long scopedId = userIdOf("ds8-manager");
    performOk(
        authed(
            json(
                put("/api/users/" + scopedId + "/data-scope"),
                Map.of("type", "COMPANY", "companyId", companyA, "version", 0)),
            admin));

    assertScopeDenied(
        get("/api/inventory/stock").param("companyId", String.valueOf(companyB)), scoped);
    assertScopeDenied(
        get("/api/inventory/movements").param("companyId", String.valueOf(companyB)), scoped);
    assertScopeDenied(
        get("/api/inventory/reports/valuation").param("companyId", String.valueOf(companyB)),
        scoped);
    assertScopeDenied(
        get("/api/inventory/lots").param("companyId", String.valueOf(companyB)), scoped);
    assertScopeDenied(
        get("/api/inventory/lots/expiring").param("companyId", String.valueOf(companyB)), scoped);
    assertScopeDenied(
        get("/api/inventory/serials").param("companyId", String.valueOf(companyB)), scoped);
    mockMvc.perform(authed(get("/api/inventory/stock"), scoped)).andExpect(status().isOk());

    String warehouseScoped = loginAs(admin, "ds8-warehouse", Role.MANAGER);
    long warehouseScopedId = userIdOf("ds8-warehouse");
    performOk(
        authed(
            json(
                put("/api/users/" + warehouseScopedId + "/data-scope"),
                Map.of(
                    "type", "WAREHOUSE",
                    "companyId", companyA,
                    "plantId", plantA,
                    "warehouseId", warehouseA,
                    "version", 0)),
            admin));
    assertScopeDenied(
        get("/api/inventory/reports/valuation")
            .param("companyId", String.valueOf(companyA))
            .param("warehouseId", "999999"),
        warehouseScoped);
    mockMvc
        .perform(authed(get("/api/inventory/stock"), warehouseScoped))
        .andExpect(status().isOk());
  }

  private long createWarehouse(String token, long plantId, String code) throws Exception {
    performOk(
        authed(
            json(
                post("/api/masterdata/warehouses"),
                Map.of(
                    "plantId", plantId,
                    "code", code,
                    "name", "范围仓库 " + code,
                    "warehouseType", "STANDARD")),
            token));
    Long id = jdbcTemplate.queryForObject("SELECT id FROM warehouse WHERE code = ?", Long.class, code);
    if (id == null) {
      throw new IllegalStateException("仓库不存在：" + code);
    }
    return id;
  }

  private long createProject(String token, long companyId, String name) throws Exception {
    return performOk(
            authed(
                json(
                    post("/api/projects"),
                    Map.of(
                        "companyId", companyId,
                        "name", name,
                        "currency", "CNY",
                        "startDate", LocalDate.now(ZoneOffset.UTC).toString())),
                token))
        .path("id")
        .asLong();
  }

  private long createAsset(String token, long companyId, String name) throws Exception {
    return createAsset(token, companyId, null, name);
  }

  private long createAsset(String token, long companyId, Long plantId, String name)
      throws Exception {
    Map<String, Object> body = new java.util.LinkedHashMap<>();
    body.put("companyId", companyId);
    if (plantId != null) {
      body.put("plantId", plantId);
    }
    body.put("category", "电子设备");
    body.put("name", name);
    body.put("cost", 1000);
    body.put("salvageValue", 0);
    body.put("usefulLifeMonths", 12);
    body.put("depreciationMethod", "STRAIGHT_LINE");
    return performOk(authed(json(post("/api/assets"), body), token)).path("id").asLong();
  }

  private long createBom(String token, long companyId, long itemId, long componentItemId)
      throws Exception {
    long bomId =
        performOk(
                authed(
                    json(
                        post("/api/manufacturing/boms"),
                        Map.of(
                            "companyId", companyId,
                            "itemId", itemId,
                            "version", "V1",
                            "lines",
                                java.util.List.of(
                                    Map.of(
                                        "componentItemId", componentItemId,
                                        "qty", 1,
                                        "uom", "EA")))),
                    token))
            .path("id")
            .asLong();
    performOk(authed(post("/api/manufacturing/boms/" + bomId + "/activate"), token));
    return bomId;
  }

  private long createWorkOrder(
      String token, long companyId, long plantId, long itemId, long bomId) throws Exception {
    return performOk(
            authed(
                json(
                    post("/api/manufacturing/work-orders"),
                    Map.of(
                        "companyId", companyId,
                        "plantId", plantId,
                        "itemId", itemId,
                        "bomId", bomId,
                        "qty", 5)),
                token))
        .path("id")
        .asLong();
  }

  private long createWorkCenter(
      String token, long companyId, long plantId, String code) throws Exception {
    return performOk(
            authed(
                json(
                    post("/api/manufacturing/work-centers"),
                    Map.of(
                        "companyId", companyId,
                        "plantId", plantId,
                        "code", code,
                        "name", "范围工作中心 " + code,
                        "capacityPerDay", 8,
                        "hourlyRate", 10)),
                token))
        .path("id")
        .asLong();
  }

  private long createRouting(
      String token, long companyId, long itemId, long workCenterId) throws Exception {
    return performOk(
            authed(
                json(
                    post("/api/manufacturing/routings"),
                    Map.of(
                        "companyId", companyId,
                        "itemId", itemId,
                        "version", "V1",
                        "operations", java.util.List.of(
                            Map.of(
                                "opNo", 10,
                                "name", "装配",
                                "workCenterId", workCenterId,
                                "setupMinutes", 1,
                                "runMinutesPerUnit", 1)))),
                token))
        .path("id")
        .asLong();
  }

  private void assertScopeDenied(
      AbstractMockHttpServletRequestBuilder<?> request, String token) throws Exception {
    mockMvc
        .perform(authed(request, token))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value(4009));
  }

  private long createAccount(
      String token, long companyId, String code, String name, String type, String normalBalance)
      throws Exception {
    return performOk(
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
                token))
        .path("id")
        .asLong();
  }

  private long postManualJournal(
      String token, long companyId, LocalDate entryDate, long debitAccount, long creditAccount)
      throws Exception {
    return performOk(
            authed(
                json(
                    post("/api/finance/manual-journals"),
                    Map.of(
                        "companyId", companyId,
                        "entryDate", entryDate.toString(),
                        "currency", "CNY",
                        "description", "范围用例",
                        "lines",
                            java.util.List.of(
                                Map.of("accountId", debitAccount, "debit", 100, "credit", 0),
                                Map.of("accountId", creditAccount, "debit", 0, "credit", 100)))),
                token))
        .path("id")
        .asLong();
  }

  private int versionOf(long id) {
    Integer version =
        jdbcTemplate.queryForObject("SELECT version FROM sys_user WHERE id = ?", Integer.class, id);
    if (version == null) {
      throw new IllegalStateException("用户不存在：" + id);
    }
    return version;
  }

  private String scopeOf(long id) {
    return jdbcTemplate.queryForObject(
        "SELECT data_scope FROM sys_user WHERE id = ?", String.class, id);
  }

  private long createPlant(String token, long companyId, String code) throws Exception {
    performOk(
        authed(
            json(
                post("/api/masterdata/plants"),
                Map.of("companyId", companyId, "code", code, "name", "范围工厂 " + code)),
            token));
    Long id = jdbcTemplate.queryForObject("SELECT id FROM plant WHERE code = ?", Long.class, code);
    if (id == null) {
      throw new IllegalStateException("工厂不存在：" + code);
    }
    return id;
  }

  private long createSupplier(String token, String code) throws Exception {
    performOk(
        authed(
            json(
                post("/api/suppliers"),
                Map.of("code", code, "name", "范围供应商 " + code, "category", "电子")),
            token));
    Long id =
        jdbcTemplate.queryForObject("SELECT id FROM supplier WHERE code = ?", Long.class, code);
    if (id == null) {
      throw new IllegalStateException("供应商不存在：" + code);
    }
    return id;
  }

  private long createItem(String token, String code) throws Exception {
    Map<String, Object> body = new java.util.LinkedHashMap<>();
    body.put("code", code);
    body.put("name", "范围物料 " + code);
    body.put("itemType", "RAW");
    body.put("baseUom", "EA");
    body.put("valuationMethod", "AVCO");
    performOk(authed(json(post("/api/masterdata/items"), body), token));
    Long id = jdbcTemplate.queryForObject("SELECT id FROM item WHERE code = ?", Long.class, code);
    if (id == null) {
      throw new IllegalStateException("物料不存在：" + code);
    }
    return id;
  }

  private long createPo(
      String token, long companyId, long plantId, long supplierId, long itemId) throws Exception {
    return performOk(
            authed(
                json(
                    post("/api/procurement/purchase-orders"),
                    Map.of(
                        "companyId", companyId,
                        "supplierId", supplierId,
                        "plantId", plantId,
                        "currency", "CNY",
                        "lines", java.util.List.of(
                            Map.of("itemId", itemId, "qty", 1, "uom", "EA", "price", 10)))),
                token))
        .path("id")
        .asLong();
  }

  private long createCustomer(String token, String code) throws Exception {
    performOk(
        authed(
            json(
                post("/api/masterdata/customers"),
                Map.of("code", code, "name", "范围客户 " + code, "currency", "CNY")),
            token));
    Long id =
        jdbcTemplate.queryForObject("SELECT id FROM customer WHERE code = ?", Long.class, code);
    if (id == null) {
      throw new IllegalStateException("客户不存在：" + code);
    }
    return id;
  }

  private long createSalesOrder(
      String token, long companyId, long customerId, long itemId) throws Exception {
    return performOk(
            authed(
                json(
                    post("/api/sales/orders"),
                    Map.of(
                        "companyId", companyId,
                        "customerId", customerId,
                        "currency", "CNY",
                        "lines", java.util.List.of(
                            Map.of("itemId", itemId, "qty", 1, "uom", "EA", "unitPrice", 10)))),
                token))
        .path("id")
        .asLong();
  }

  private long createCompany(String token, String code) throws Exception {
    performOk(
        authed(
            json(
                post("/api/masterdata/companies"),
                Map.of(
                    "code", code, "name", "数据范围公司 " + code, "baseCurrency", "CNY", "country", "CN")),
            token));
    Long id =
        jdbcTemplate.queryForObject("SELECT id FROM company WHERE code = ?", Long.class, code);
    if (id == null) {
      throw new IllegalStateException("公司不存在：" + code);
    }
    return id;
  }

  private String loginAs(String adminToken, String username, Role role) throws Exception {
    performOk(
        authed(
            json(
                post("/api/users"),
                Map.of(
                    "username", username,
                    "password", DEFAULT_PASSWORD,
                    "name", "数据范围账号",
                    "role", role.name(),
                    "department", "PURCHASE")),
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
