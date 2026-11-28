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

/** E5 质量：召回流（docs/erp/37 §4.5、QMS-015）。 */
@Transactional
class QualityRecallApiIntegrationTest extends AbstractIntegrationTest {

  @Test
  @DisplayName("召回冻结批次可用库存；取消释放；关闭保留冻结且状态守卫生效")
  void recallFreezesLotAndCancelReleases() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    long companyId = createCompany(admin, "RCL-CO");
    long plantId = createPlant(admin, companyId, "RCL-PL");
    long warehouseId = createWarehouse(admin, plantId, "RCL-WH");
    long supplierId = createSupplier(admin, "RCL-SUP");
    long itemId = createItem(admin, "RCL-IT");
    configureFinance(companyId);
    String buyer = loginAs(admin, "rcl-buyer", Role.MANAGER);
    String approver = loginAs(admin, "rcl-approver", Role.ADMIN);
    String receiver = loginAs(admin, "rcl-receiver", Role.MANAGER);
    receive(buyer, approver, receiver, companyId, plantId, warehouseId, supplierId, itemId);

    JsonNode recall =
        performOk(
            authed(
                json(
                    post("/api/quality/recalls"),
                    Map.of(
                        "companyId", companyId,
                        "itemId", itemId,
                        "lotNo", "RCL-LOT",
                        "supplierId", supplierId,
                        "reason", "客户投诉批次异常")),
                admin));
    long recallId = recall.path("id").asLong();
    assertThat(recall.path("heldQty").decimalValue()).isEqualByComparingTo("10.000000");
    assertThat(recall.path("status").asText()).isEqualTo("OPEN");
    assertStock(admin, companyId, warehouseId, itemId, "10", "10", "0");

    JsonNode canceled =
        performOk(
            authed(
                json(
                    post("/api/quality/recalls/" + recallId + "/cancel"),
                    Map.of("reason", "误判，恢复库存")),
                admin));
    assertThat(canceled.path("status").asText()).isEqualTo("CANCELED");
    assertStock(admin, companyId, warehouseId, itemId, "10", "0", "10");

    JsonNode second =
        performOk(
            authed(
                json(
                    post("/api/quality/recalls"),
                    Map.of(
                        "companyId", companyId,
                        "itemId", itemId,
                        "lotNo", "RCL-LOT",
                        "reason", "再次确认异常")),
                admin));
    long secondId = second.path("id").asLong();
    JsonNode closed =
        performOk(
            authed(
                json(
                    post("/api/quality/recalls/" + secondId + "/close"),
                    Map.of("disposition", "全部报废")),
                admin));
    assertThat(closed.path("status").asText()).isEqualTo("CLOSED");
    assertThat(closed.path("disposition").asText()).isEqualTo("全部报废");
    assertStock(admin, companyId, warehouseId, itemId, "10", "10", "0");

    mockMvc
        .perform(
            authed(
                json(
                    post("/api/quality/recalls/" + secondId + "/close"),
                    Map.of("disposition", "重复关闭")),
                admin))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2721));
    mockMvc
        .perform(
            authed(
                json(
                    post("/api/quality/recalls/" + secondId + "/cancel"),
                    Map.of("reason", "关闭后取消")),
                admin))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2721));

    JsonNode page =
        performOk(
            authed(
                get("/api/quality/recalls")
                    .param("companyId", String.valueOf(companyId))
                    .param("status", "CLOSED"),
                admin));
    assertThat(page.path("total").asLong()).isEqualTo(1);
  }

  @Test
  @DisplayName("召回按批次反查客户生成通知；重复生成幂等；发送/回执状态机与审计")
  void recallNoticesTrackAffectedCustomers() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    long companyId = createCompany(admin, "NTF-CO");
    long itemId = createItem(admin, "NTF-IT");
    long customerA = createCustomer(admin, "NTF-CUS-A", "客户甲");
    long customerB = createCustomer(admin, "NTF-CUS-B", "客户乙");

    long shipmentA1 = insertShipment(companyId, customerA, "NTF-S-1", "SHIPPED");
    insertShipmentLine(shipmentA1, 1, itemId, "NTF-LOT", "3");
    insertShipmentLine(shipmentA1, 2, itemId, "OTHER-LOT", "99");
    long shipmentA2 = insertShipment(companyId, customerA, "NTF-S-2", "DELIVERED");
    insertShipmentLine(shipmentA2, 1, itemId, "NTF-LOT", "2");
    long shipmentB = insertShipment(companyId, customerB, "NTF-S-3", "SHIPPED");
    insertShipmentLine(shipmentB, 1, itemId, "NTF-LOT", "5");
    long shipmentCanceled = insertShipment(companyId, customerB, "NTF-S-4", "CANCELED");
    insertShipmentLine(shipmentCanceled, 1, itemId, "NTF-LOT", "100");

    JsonNode recall =
        performOk(
            authed(
                json(
                    post("/api/quality/recalls"),
                    Map.of(
                        "companyId", companyId,
                        "itemId", itemId,
                        "lotNo", "NTF-LOT",
                        "reason", "批次污染")),
                admin));
    long recallId = recall.path("id").asLong();

    JsonNode empty =
        performOk(authed(get("/api/quality/recalls/" + recallId + "/notices"), admin));
    assertThat(empty.size()).isZero();

    JsonNode notices =
        performOk(
            authed(post("/api/quality/recalls/" + recallId + "/notices/generate"), admin));
    assertThat(notices.size()).isEqualTo(2);
    JsonNode noticeA = notices.get(0);
    JsonNode noticeB = notices.get(1);
    assertThat(noticeA.path("customerId").asLong()).isEqualTo(customerA);
    assertThat(noticeA.path("shipmentCount").asInt()).isEqualTo(2);
    assertThat(noticeA.path("shippedQty").decimalValue()).isEqualByComparingTo("5");
    assertThat(noticeA.path("status").asText()).isEqualTo("PENDING");
    assertThat(noticeA.path("channel").asText()).isEqualTo("PORTAL");
    assertThat(noticeA.path("message").asText()).contains("批次 NTF-LOT").contains("批次污染");
    assertThat(noticeB.path("customerId").asLong()).isEqualTo(customerB);
    assertThat(noticeB.path("shipmentCount").asInt()).isEqualTo(1);
    assertThat(noticeB.path("shippedQty").decimalValue()).isEqualByComparingTo("5");

    JsonNode again =
        performOk(
            authed(post("/api/quality/recalls/" + recallId + "/notices/generate"), admin));
    assertThat(again.size()).isEqualTo(2);

    long noticeAId = noticeA.path("id").asLong();
    long noticeBId = noticeB.path("id").asLong();

    mockMvc
        .perform(
            authed(
                post("/api/quality/recalls/" + recallId + "/notices/" + noticeBId + "/ack"),
                admin))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2727));

    JsonNode sent =
        performOk(
            authed(
                post("/api/quality/recalls/" + recallId + "/notices/" + noticeAId + "/send"),
                admin));
    assertThat(sent.path("status").asText()).isEqualTo("SENT");
    assertThat(sent.path("sentAt").isNull()).isFalse();

    mockMvc
        .perform(
            authed(
                post("/api/quality/recalls/" + recallId + "/notices/" + noticeAId + "/send"),
                admin))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2727));

    JsonNode acknowledged =
        performOk(
            authed(
                post("/api/quality/recalls/" + recallId + "/notices/" + noticeAId + "/ack"),
                admin));
    assertThat(acknowledged.path("status").asText()).isEqualTo("ACKNOWLEDGED");
    assertThat(acknowledged.path("acknowledgedAt").isNull()).isFalse();

    JsonNode refreshed =
        performOk(
            authed(post("/api/quality/recalls/" + recallId + "/notices/generate"), admin));
    for (JsonNode row : refreshed) {
      if (row.path("customerId").asLong() == customerA) {
        assertThat(row.path("status").asText()).isEqualTo("ACKNOWLEDGED");
      }
    }

    mockMvc
        .perform(
            authed(
                post("/api/quality/recalls/" + recallId + "/notices/999999/send"), admin))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2726));

    performOk(
        authed(
            json(
                post("/api/quality/recalls/" + recallId + "/cancel"),
                Map.of("reason", "通知用例结束")),
            admin));
    mockMvc
        .perform(
            authed(post("/api/quality/recalls/" + recallId + "/notices/generate"), admin))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2728));

    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM audit_log WHERE action = 'QUALITY_RECALL_NOTICE_GENERATE'"
                    + " AND target_id = ?",
                Long.class,
                recallId))
        .isEqualTo(3);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM audit_log WHERE action IN"
                    + " ('QUALITY_RECALL_NOTICE_SEND', 'QUALITY_RECALL_NOTICE_ACK')"
                    + " AND target_id = ?",
                Long.class,
                recallId))
        .isEqualTo(2);
  }

  private long createCustomer(String token, String code, String name) throws Exception {
    JsonNode created =
        performOk(
            authed(
                json(
                    post("/api/masterdata/customers"),
                    Map.of("code", code, "name", name, "currency", "CNY")),
                token));
    return created.path("id").asLong();
  }

  private long insertShipment(long companyId, long customerId, String shipmentNo, String status) {
    jdbcTemplate.update(
        "INSERT INTO sales_shipment (shipment_no, company_id, customer_id, order_id,"
            + " warehouse_id, status) VALUES (?, ?, ?, 0, 0, ?)",
        shipmentNo,
        companyId,
        customerId,
        status);
    Long id =
        jdbcTemplate.queryForObject(
            "SELECT id FROM sales_shipment WHERE shipment_no = ?", Long.class, shipmentNo);
    if (id == null) {
      throw new IllegalStateException("发货单不存在：" + shipmentNo);
    }
    return id;
  }

  private void insertShipmentLine(
      long shipmentId, int lineNo, long itemId, String lotNo, String qty) {
    jdbcTemplate.update(
        "INSERT INTO sales_shipment_line (shipment_id, line_no, order_line_id, item_id, lot_no,"
            + " location_id, qty) VALUES (?, ?, 0, ?, ?, 0, ?)",
        shipmentId,
        lineNo,
        itemId,
        lotNo,
        new java.math.BigDecimal(qty));
  }

  private void assertStock(
      String token,
      long companyId,
      long warehouseId,
      long itemId,
      String onHand,
      String frozen,
      String available)
      throws Exception {
    JsonNode page =
        performOk(
            authed(
                get("/api/inventory/stock")
                    .param("companyId", String.valueOf(companyId))
                    .param("warehouseId", String.valueOf(warehouseId))
                    .param("itemId", String.valueOf(itemId))
                    .param("size", "100"),
                token));
    JsonNode row = null;
    for (JsonNode candidate : page.path("list")) {
      if ("RCL-LOT".equals(candidate.path("lotNo").asText())) {
        row = candidate;
      }
    }
    assertThat(row).isNotNull();
    assertThat(row.path("qtyOnHand").decimalValue()).isEqualByComparingTo(onHand);
    assertThat(row.path("qtyFrozen").decimalValue()).isEqualByComparingTo(frozen);
    assertThat(row.path("availableQty").decimalValue()).isEqualByComparingTo(available);
  }

  private void receive(
      String buyer,
      String approver,
      String receiver,
      long companyId,
      long plantId,
      long warehouseId,
      long supplierId,
      long itemId)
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
    performOk(
        authed(
            json(
                post("/api/procurement/goods-receipts"),
                Map.of(
                    "poId", poId,
                    "warehouseId", warehouseId,
                    "lines", List.of(
                        Map.of("poLineId", poLineId, "qty", 10, "lotNo", "RCL-LOT")))),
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
                Map.of("code", code, "name", "召回公司 " + code, "baseCurrency", "CNY", "country", "CN")),
            token));
    return idOf("company", code);
  }

  private long createPlant(String token, long companyId, String code) throws Exception {
    performOk(
        authed(
            json(post("/api/masterdata/plants"), Map.of("companyId", companyId, "code", code, "name", "召回工厂 " + code)),
            token));
    return idOf("plant", code);
  }

  private long createWarehouse(String token, long plantId, String code) throws Exception {
    performOk(
        authed(
            json(
                post("/api/masterdata/warehouses"),
                Map.of("plantId", plantId, "code", code, "name", "召回仓库 " + code, "warehouseType", "STANDARD")),
            token));
    return idOf("warehouse", code);
  }

  private long createItem(String token, String code) throws Exception {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("code", code);
    body.put("name", "召回物料 " + code);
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
                Map.of("code", code, "name", "召回供应商 " + code, "category", "电子")),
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
                    "name", "召回用例账号",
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
