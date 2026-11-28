package com.spe.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.spe.context.system.api.Role;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

/** E2 库存：批次正向/反向追溯（docs/erp/33、37、QMS-008）。 */
@Transactional
class LotTraceApiIntegrationTest extends AbstractIntegrationTest {

  @Test
  @DisplayName("批次追溯返回收货/冲销移动并汇总净额；不存在批次 2303")
  void lotTraceShowsInboundAndReversal() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    long companyId = createCompany(admin, "TRACE-CO");
    long plantId = createPlant(admin, companyId, "TRACE-PL");
    long warehouseId = createWarehouse(admin, plantId, "TRACE-WH");
    long supplierId = createSupplier(admin, "TRACE-SUP");
    long itemId = createItem(admin, "TRACE-IT");
    configureFinance(companyId);
    String buyer = loginAs(admin, "trace-buyer", Role.MANAGER);
    String approver = loginAs(admin, "trace-approver", Role.ADMIN);
    String receiver = loginAs(admin, "trace-receiver", Role.MANAGER);

    JsonNode receipt =
        receive(buyer, approver, receiver, companyId, plantId, warehouseId, supplierId, itemId, "TRACE-LOT");
    Long lotId =
        jdbcTemplate.queryForObject(
            "SELECT id FROM inventory_lot WHERE item_id = ? AND lot_no = ?",
            Long.class,
            itemId,
            "TRACE-LOT");
    assertThat(lotId).isNotNull();

    JsonNode trace = performOk(authed(get("/api/inventory/lots/" + lotId + "/trace"), admin));
    assertThat(trace.path("lotNo").asText()).isEqualTo("TRACE-LOT");
    assertThat(trace.path("itemCode").asText()).isEqualTo("TRACE-IT");
    assertThat(trace.path("receivedQty").decimalValue()).isEqualByComparingTo("10");
    assertThat(trace.path("issuedQty").decimalValue()).isEqualByComparingTo("0");
    assertThat(trace.path("netQty").decimalValue()).isEqualByComparingTo("10");
    assertThat(trace.path("movements").size()).isEqualTo(1);
    assertThat(trace.path("movements").get(0).path("direction").asText()).isEqualTo("IN");
    assertThat(trace.path("movements").get(0).path("sourceType").asText())
        .isEqualTo("GOODS_RECEIPT");

    performOk(
        authed(
            json(
                post("/api/procurement/goods-receipts/" + receipt.path("id").asLong() + "/reverse"),
                Map.of("reason", "批次追溯测试", "version", receipt.path("version").asInt())),
            receiver));

    JsonNode afterReverse =
        performOk(authed(get("/api/inventory/lots/" + lotId + "/trace"), admin));
    assertThat(afterReverse.path("movements").size()).isEqualTo(2);
    assertThat(afterReverse.path("receivedQty").decimalValue()).isEqualByComparingTo("10");
    assertThat(afterReverse.path("issuedQty").decimalValue()).isEqualByComparingTo("10");
    assertThat(afterReverse.path("netQty").decimalValue()).isEqualByComparingTo("0");
    assertThat(afterReverse.path("movements").get(1).path("direction").asText()).isEqualTo("OUT");

    mockMvc
        .perform(authed(get("/api/inventory/lots/999999/trace"), admin))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2303));
  }

  private JsonNode receive(
      String buyer,
      String approver,
      String receiver,
      long companyId,
      long plantId,
      long warehouseId,
      long supplierId,
      long itemId,
      String lotNo)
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
                        "lines", List.of(
                            Map.of("itemId", itemId, "qty", 10, "uom", "EA", "price", 10)))),
                buyer));
    long poId = po.path("id").asLong();
    long poLineId = po.path("lines").get(0).path("id").asLong();
    JsonNode approved =
        performOk(
            authed(
                json(post("/api/procurement/purchase-orders/" + poId + "/approve"), Map.of("version", 0)),
                approver));
    performOk(
        authed(
            json(
                post("/api/procurement/purchase-orders/" + poId + "/send"),
                Map.of("version", approved.path("version").asInt())),
            approver));
    return performOk(
        authed(
            json(
                post("/api/procurement/goods-receipts"),
                Map.of(
                    "poId", poId,
                    "warehouseId", warehouseId,
                    "lines", List.of(
                        Map.of("poLineId", poLineId, "qty", 10, "lotNo", lotNo)))),
            receiver));
  }

  private void configureFinance(long companyId) {
    long inventory = insertAccount(companyId, "1405", "库存商品", "ASSET");
    long grIr = insertAccount(companyId, "2150", "GR/IR 暂估", "LIABILITY");
    insertMapping(companyId, "GOODS_RECEIPT", inventory, grIr);
  }

  private long insertAccount(long companyId, String code, String name, String type) {
    jdbcTemplate.update(
        "INSERT INTO gl_account (company_id, code, name, account_type, normal_balance,"
            + " requires_cost_center, status, version) VALUES (?, ?, ?, ?, 'DEBIT', 0, 'ACTIVE', 0)",
        companyId,
        code,
        name,
        type);
    Long id =
        jdbcTemplate.queryForObject(
            "SELECT id FROM gl_account WHERE company_id = ? AND code = ?", Long.class, companyId, code);
    if (id == null) {
      throw new IllegalStateException("科目不存在：" + code);
    }
    return id;
  }

  private void insertMapping(long companyId, String eventType, long debit, long credit) {
    jdbcTemplate.update(
        "INSERT INTO account_mapping (company_id, event_type, dimension, debit_account_id,"
            + " credit_account_id, tax_account_id, valid_from, status, version)"
            + " VALUES (?, ?, '', ?, ?, NULL, ?, 'ACTIVE', 0)",
        companyId,
        eventType,
        debit,
        credit,
        java.sql.Date.valueOf(LocalDate.now().minusDays(1)));
  }

  private long createCompany(String token, String code) throws Exception {
    performOk(
        authed(
            json(
                post("/api/masterdata/companies"),
                Map.of("code", code, "name", "追溯公司 " + code, "baseCurrency", "CNY", "country", "CN")),
            token));
    return idOf("company", code);
  }

  private long createPlant(String token, long companyId, String code) throws Exception {
    performOk(
        authed(
            json(post("/api/masterdata/plants"), Map.of("companyId", companyId, "code", code, "name", "追溯工厂 " + code)),
            token));
    return idOf("plant", code);
  }

  private long createWarehouse(String token, long plantId, String code) throws Exception {
    performOk(
        authed(
            json(
                post("/api/masterdata/warehouses"),
                Map.of("plantId", plantId, "code", code, "name", "追溯仓库 " + code, "warehouseType", "STANDARD")),
            token));
    return idOf("warehouse", code);
  }

  private long createItem(String token, String code) throws Exception {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("code", code);
    body.put("name", "追溯物料 " + code);
    body.put("itemType", "RAW");
    body.put("baseUom", "EA");
    body.put("valuationMethod", "AVCO");
    body.put("lotControlled", true);
    performOk(authed(json(post("/api/masterdata/items"), body), token));
    return idOf("item", code);
  }

  private long createSupplier(String token, String code) throws Exception {
    performOk(
        authed(
            json(
                post("/api/suppliers"),
                Map.of("code", code, "name", "追溯供应商 " + code, "category", "电子")),
            token));
    return idOf("supplier", code);
  }

  private long idOf(String table, String code) {
    Long id = jdbcTemplate.queryForObject("SELECT id FROM " + table + " WHERE code = ?", Long.class, code);
    if (id == null) {
      throw new IllegalStateException(table + " 不存在：" + code);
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
                    "name", "追溯用例账号",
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
