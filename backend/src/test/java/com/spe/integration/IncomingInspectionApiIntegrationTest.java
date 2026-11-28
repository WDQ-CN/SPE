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

/** 收货自动 IQC 与待检库存隔离（docs/erp/37，QMS-002/003）。 */
@Transactional
class IncomingInspectionApiIntegrationTest extends AbstractIntegrationTest {

  @Test
  @DisplayName("收货按有效 IQC 计划自动建检验单并冻结；PASS 释放、FAIL 保持冻结、冲销取消待检")
  void goodsReceiptDrivesIncomingInspection() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    long companyId = createCompany(admin, "IQC-CO");
    long plantId = createPlant(admin, companyId, "IQC-PL");
    long warehouseId = createWarehouse(admin, plantId, "IQC-WH");
    long itemId = createItem(admin, "IQC-IT");
    long supplierId = createSupplier(admin, "IQC-SUP");
    configureFinance(companyId);

    String buyer = loginAs(admin, "iqc-buyer", Role.MANAGER);
    String approver = loginAs(admin, "iqc-approver", Role.ADMIN);
    String receiver = loginAs(admin, "iqc-receiver", Role.MANAGER);

    long planId = createActiveIqcPlan(admin, companyId, itemId, supplierId);

    JsonNode receipt1 = receive(buyer, approver, receiver, companyId, plantId, warehouseId, supplierId, itemId, 10, "IQC-LOT-1");
    JsonNode inspection1 = singlePendingInspection(admin, companyId, receipt1);
    assertThat(inspection1.path("planId").asLong()).isEqualTo(planId);
    assertThat(inspection1.path("sourceType").asText()).isEqualTo("GOODS_RECEIPT");
    assertThat(inspection1.path("sourceLineId").asLong())
        .isEqualTo(receipt1.path("lines").get(0).path("id").asLong());
    assertStock(admin, companyId, warehouseId, itemId, "IQC-LOT-1", "10", "10", "0");

    JsonNode passed =
        performOk(
            authed(
                json(
                    post("/api/quality/inspection-orders/" + inspection1.path("id").asLong() + "/results"),
                    Map.of("lines", List.of(Map.of("name", "外观", "result", "PASS")))),
                admin));
    assertThat(passed.path("status").asText()).isEqualTo("PASSED");
    assertThat(passed.path("ncrId").isNull()).isTrue();
    assertStock(admin, companyId, warehouseId, itemId, "IQC-LOT-1", "10", "0", "10");

    JsonNode receipt2 = receive(buyer, approver, receiver, companyId, plantId, warehouseId, supplierId, itemId, 5, "IQC-LOT-2");
    JsonNode inspection2 = singlePendingInspection(admin, companyId, receipt2);
    JsonNode failed =
        performOk(
            authed(
                json(
                    post("/api/quality/inspection-orders/" + inspection2.path("id").asLong() + "/results"),
                    Map.of("lines", List.of(Map.of("name", "外观", "result", "FAIL")))),
                admin));
    assertThat(failed.path("status").asText()).isEqualTo("FAILED");
    long ncrId = failed.path("ncrId").asLong();
    assertThat(ncrId).isPositive();
    assertStock(admin, companyId, warehouseId, itemId, "IQC-LOT-2", "5", "5", "0");

    // 让步接收：提交处置后必须由他人审批，审批通过才放行检验与质量隔离
    performOk(
        authed(
            json(
                post("/api/quality/ncrs/" + ncrId + "/disposition"),
                Map.of("disposition", "DEVIATE", "reason", "客户同意让步接收")),
            admin));
    assertStock(admin, companyId, warehouseId, itemId, "IQC-LOT-2", "5", "5", "0");
    performOk(
        authed(
            post("/api/quality/ncrs/" + ncrId + "/disposition/approve"), approver));
    assertStock(admin, companyId, warehouseId, itemId, "IQC-LOT-2", "5", "0", "5");

    JsonNode receipt3 = receive(buyer, approver, receiver, companyId, plantId, warehouseId, supplierId, itemId, 7, "IQC-LOT-3");
    JsonNode inspection3 = singlePendingInspection(admin, companyId, receipt3);
    JsonNode reversed =
        performOk(
            authed(
                json(
                    post("/api/procurement/goods-receipts/" + receipt3.path("id").asLong() + "/reverse"),
                    Map.of("reason", "收货批次错误", "version", receipt3.path("version").asInt())),
                receiver));
    assertThat(reversed.path("status").asText()).isEqualTo("REVERSED");
    String canceledStatus =
        jdbcTemplate.queryForObject(
            "SELECT status FROM inspection_order WHERE id = ?",
            String.class,
            inspection3.path("id").asLong());
    assertThat(canceledStatus).isEqualTo("CANCELED");
    assertStock(admin, companyId, warehouseId, itemId, "IQC-LOT-3", "0", "0", "0");
  }

  private long createActiveIqcPlan(
      String admin, long companyId, long itemId, long supplierId) throws Exception {
    JsonNode plan =
        performOk(
            authed(
                json(
                    post("/api/quality/inspection-plans"),
                    Map.of(
                        "companyId", companyId,
                        "itemId", itemId,
                        "supplierId", supplierId,
                        "inspectionType", "IQC",
                        "samplingPlan", "全检",
                        "characteristics", List.of(Map.of("name", "外观", "critical", true)))),
                admin));
    long planId = plan.path("id").asLong();
    performOk(authed(post("/api/quality/inspection-plans/" + planId + "/activate"), admin));
    return planId;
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
      int qty,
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
                            Map.of("itemId", itemId, "qty", qty, "uom", "EA", "price", 100)))),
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
                        Map.of("poLineId", poLineId, "qty", qty, "lotNo", lotNo)))),
            receiver));
  }

  private JsonNode singlePendingInspection(String admin, long companyId, JsonNode receipt)
      throws Exception {
    JsonNode page =
        performOk(
            authed(
                get("/api/quality/inspection-orders")
                    .param("companyId", String.valueOf(companyId))
                    .param("status", "PENDING")
                    .param("size", "100"),
                admin));
    JsonNode matched = null;
    int count = 0;
    for (JsonNode row : page.path("list")) {
      if (row.path("sourceId").asLong() == receipt.path("id").asLong()) {
        matched = row;
        count++;
      }
    }
    assertThat(count).isEqualTo(1);
    assertThat(matched).isNotNull();
    return matched;
  }

  private void assertStock(
      String token,
      long companyId,
      long warehouseId,
      long itemId,
      String lotNo,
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
      if (lotNo.equals(candidate.path("lotNo").asText())) {
        row = candidate;
      }
    }
    assertThat(row).isNotNull();
    assertThat(row.path("qtyOnHand").decimalValue()).isEqualByComparingTo(onHand);
    assertThat(row.path("qtyFrozen").decimalValue()).isEqualByComparingTo(frozen);
    assertThat(row.path("availableQty").decimalValue()).isEqualByComparingTo(available);
  }

  private long createCompany(String token, String code) throws Exception {
    performOk(
        authed(
            json(
                post("/api/masterdata/companies"),
                Map.of("code", code, "name", "IQC 公司 " + code, "baseCurrency", "CNY", "country", "CN")),
            token));
    return idOf("company", code);
  }

  private long createPlant(String token, long companyId, String code) throws Exception {
    performOk(
        authed(
            json(post("/api/masterdata/plants"), Map.of("companyId", companyId, "code", code, "name", "IQC 工厂 " + code)),
            token));
    return idOf("plant", code);
  }

  private long createWarehouse(String token, long plantId, String code) throws Exception {
    performOk(
        authed(
            json(
                post("/api/masterdata/warehouses"),
                Map.of("plantId", plantId, "code", code, "name", "IQC 仓库 " + code, "warehouseType", "STANDARD")),
            token));
    return idOf("warehouse", code);
  }

  private long createItem(String token, String code) throws Exception {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("code", code);
    body.put("name", "IQC 物料 " + code);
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
            json(post("/api/suppliers"), Map.of("code", code, "name", "IQC 供应商 " + code, "category", "电子")),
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
                    "name", "IQC 用例账号",
                    "role", role.name(),
                    "department", "QUALITY")),
            adminToken));
    return login(username, DEFAULT_PASSWORD);
  }

  private void configureFinance(long companyId) {
    long inventory = insertAccount(companyId, "1405", "库存商品", "ASSET", "DEBIT");
    long grIr = insertAccount(companyId, "2150", "GR/IR 暂估", "LIABILITY", "CREDIT");
    insertMapping(companyId, "GOODS_RECEIPT", inventory, grIr);
  }

  private long insertAccount(
      long companyId, String code, String name, String type, String normalBalance) {
    jdbcTemplate.update(
        "INSERT INTO gl_account (company_id, code, name, account_type, normal_balance,"
            + " requires_cost_center, status, version) VALUES (?, ?, ?, ?, ?, 0, 'ACTIVE', 0)",
        companyId,
        code,
        name,
        type,
        normalBalance);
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
