package com.spe.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

/** E4 MRP：需求净算、在途/在制抵扣、多级 BOM 展开与循环守卫（docs/erp/36、MFG-002）。 */
@Transactional
class MrpApiIntegrationTest extends AbstractIntegrationTest {

  @Test
  @DisplayName("销售需求经库存/在制/在途净算后多级展开为计划订单")
  void mrpNettingAndExplosion() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    long companyId = createCompany(admin, "MRP-CO");
    long plantId = createPlant(admin, companyId, "MRP-PL");
    long warehouseId = createWarehouse(admin, plantId, "MRP-WH");
    long locationId = createLocation(admin, warehouseId, "MRP-BIN");
    long customerId = createCustomer(admin, "MRP-CUS", 10000);
    long supplierId = createSupplier(admin, "MRP-SUP");
    long finished = createItem(admin, "MRP-FG", "FINISHED");
    long semi = createItem(admin, "MRP-SEMI", "FINISHED");
    long raw = createItem(admin, "MRP-RAW", "RAW");
    insertStock(companyId, plantId, warehouseId, locationId, semi, "4", "10");
    insertStock(companyId, plantId, warehouseId, locationId, raw, "10", "5");

    long finishedBom = createBom(admin, companyId, finished, semi, "2");
    createBom(admin, companyId, semi, raw, "3");

    JsonNode workOrder =
        performOk(
            authed(
                json(
                    post("/api/manufacturing/work-orders"),
                    Map.of(
                        "companyId", companyId,
                        "plantId", plantId,
                        "itemId", finished,
                        "bomId", finishedBom,
                        "qty", 3)),
                admin));
    long workOrderId = workOrder.path("id").asLong();
    performOk(authed(post("/api/manufacturing/work-orders/" + workOrderId + "/release"), admin));

    // 采购在途 5：直接落一条已审批 PO，覆盖 MRP 对 open PO 的净算
    jdbcTemplate.update(
        "INSERT INTO purchase_order (doc_no, company_id, supplier_id, plant_id, currency,"
            + " amount, status, created_by) VALUES ('PO-MRP-1', ?, ?, ?, 'CNY', 25, 'APPROVED', 1)",
        companyId,
        supplierId,
        plantId);
    Long poId =
        jdbcTemplate.queryForObject(
            "SELECT id FROM purchase_order WHERE doc_no = 'PO-MRP-1'", Long.class);
    jdbcTemplate.update(
        "INSERT INTO purchase_order_line (po_id, line_no, item_id, qty, uom, price, amount,"
            + " received_qty, invoiced_qty, returned_qty) VALUES (?, 1, ?, 5, 'EA', 5, 25, 0, 0, 0)",
        poId,
        raw);

    JsonNode salesOrder =
        performOk(
            authed(
                json(
                    post("/api/sales/orders"),
                    Map.of(
                        "companyId", companyId,
                        "customerId", customerId,
                        "currency", "CNY",
                        "lines", List.of(
                            Map.of(
                                "itemId", finished,
                                "qty", 10,
                                "uom", "EA",
                                "unitPrice", 100,
                                "discountRate", 0,
                                "taxRate", 0.13)))),
                admin));
    performOk(
        authed(
            json(
                post("/api/sales/orders/" + salesOrder.path("id").asLong() + "/confirm"),
                Map.of("overrideAtp", true, "overrideReason", "MRP 测试放行")),
            admin));

    JsonNode run =
        performOk(
            authed(
                json(
                    post("/api/manufacturing/mrp/runs"),
                    Map.of("companyId", companyId, "plantId", plantId)),
                admin));
    assertThat(run.path("status").asText()).isEqualTo("COMPLETED");
    assertThat(run.path("demandItemCount").asInt()).isEqualTo(1);
    assertThat(run.path("plannedOrderCount").asInt()).isEqualTo(3);
    JsonNode orders = run.path("plannedOrders");
    assertThat(orders.size()).isEqualTo(3);
    Map<String, JsonNode> byItem = new HashMap<>();
    for (JsonNode order : orders) {
      byItem.put(order.path("itemCode").asText(), order);
    }

    JsonNode finishedPlan = byItem.get("MRP-FG");
    assertThat(finishedPlan.path("orderType").asText()).isEqualTo("PRODUCTION");
    assertThat(finishedPlan.path("levelNo").asInt()).isZero();
    assertThat(finishedPlan.path("qty").decimalValue()).isEqualByComparingTo("7.000000");
    assertThat(finishedPlan.path("grossQty").decimalValue()).isEqualByComparingTo("10.000000");
    assertThat(finishedPlan.path("scheduledQty").decimalValue()).isEqualByComparingTo("3.000000");
    assertThat(finishedPlan.path("onHandQty").decimalValue()).isEqualByComparingTo("0.000000");

    JsonNode semiPlan = byItem.get("MRP-SEMI");
    assertThat(semiPlan.path("orderType").asText()).isEqualTo("PRODUCTION");
    assertThat(semiPlan.path("levelNo").asInt()).isEqualTo(1);
    assertThat(semiPlan.path("qty").decimalValue()).isEqualByComparingTo("16.000000");
    assertThat(semiPlan.path("grossQty").decimalValue()).isEqualByComparingTo("20.000000");
    assertThat(semiPlan.path("onHandQty").decimalValue()).isEqualByComparingTo("4.000000");

    JsonNode rawPlan = byItem.get("MRP-RAW");
    assertThat(rawPlan.path("orderType").asText()).isEqualTo("PURCHASE");
    assertThat(rawPlan.path("levelNo").asInt()).isEqualTo(2);
    assertThat(rawPlan.path("qty").decimalValue()).isEqualByComparingTo("33.000000");
    assertThat(rawPlan.path("grossQty").decimalValue()).isEqualByComparingTo("48.000000");
    assertThat(rawPlan.path("onHandQty").decimalValue()).isEqualByComparingTo("10.000000");
    assertThat(rawPlan.path("scheduledQty").decimalValue()).isEqualByComparingTo("5.000000");

    // 计划订单转工单：CREATED 工单既成为产出供给，也按 BOM 产生组件需求
    JsonNode converted =
        performOk(
            authed(
                post(
                    "/api/manufacturing/mrp/planned-orders/"
                        + finishedPlan.path("id").asLong()
                        + "/convert"),
                admin));
    assertThat(converted.path("status").asText()).isEqualTo("FIRMED");
    long convertedWorkOrderId = converted.path("workOrderId").asLong();
    assertThat(convertedWorkOrderId).isPositive();
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT status FROM work_order WHERE id = ?",
                String.class,
                convertedWorkOrderId))
        .isEqualTo("CREATED");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT qty FROM work_order WHERE id = ?",
                BigDecimal.class,
                convertedWorkOrderId))
        .isEqualByComparingTo("7.000000");
    mockMvc
        .perform(
            authed(
                post(
                    "/api/manufacturing/mrp/planned-orders/"
                        + finishedPlan.path("id").asLong()
                        + "/convert"),
                admin))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2611));

    JsonNode canceled =
        performOk(
            authed(
                post(
                    "/api/manufacturing/mrp/planned-orders/"
                        + rawPlan.path("id").asLong()
                        + "/cancel"),
                admin));
    assertThat(canceled.path("status").asText()).isEqualTo("CANCELED");
    mockMvc
        .perform(
            authed(
                post(
                    "/api/manufacturing/mrp/planned-orders/"
                        + rawPlan.path("id").asLong()
                        + "/convert"),
                admin))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2611));
    assertThat(auditCount("MRP_PLANNED_ORDER_CONVERT")).isEqualTo(1);
    assertThat(auditCount("MRP_PLANNED_ORDER_CANCEL")).isEqualTo(1);

    // 再跑一次：FG 由 3（在制）+7（新工单）满足，不再建议生产；组件需求仍按 BOM 展开
    JsonNode secondRun =
        performOk(
            authed(
                json(
                    post("/api/manufacturing/mrp/runs"),
                    Map.of("companyId", companyId, "plantId", plantId)),
                admin));
    assertThat(secondRun.path("status").asText()).isEqualTo("COMPLETED");
    assertThat(secondRun.path("plannedOrderCount").asInt()).isEqualTo(2);
    Map<String, JsonNode> secondByItem = new HashMap<>();
    for (JsonNode order : secondRun.path("plannedOrders")) {
      secondByItem.put(order.path("itemCode").asText(), order);
    }
    assertThat(secondByItem).doesNotContainKey("MRP-FG");
    assertThat(secondByItem.get("MRP-SEMI").path("qty").decimalValue())
        .isEqualByComparingTo("16.000000");
    assertThat(secondByItem.get("MRP-RAW").path("qty").decimalValue())
        .isEqualByComparingTo("33.000000");
    // 上一轮未执行的 SEMI 计划被新运行取代，不能与新计划同时转换造成重复投产
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT status FROM planned_order WHERE id = ?",
                String.class,
                semiPlan.path("id").asLong()))
        .isEqualTo("SUPERSEDED");

    JsonNode detail =
        performOk(
            authed(
                get("/api/manufacturing/mrp/runs/" + run.path("id").asLong()),
                admin));
    assertThat(detail.path("plannedOrders").size()).isEqualTo(3);
    JsonNode page =
        performOk(
            authed(
                get("/api/manufacturing/mrp/runs").param("companyId", String.valueOf(companyId)),
                admin));
    assertThat(page.path("total").asInt()).isEqualTo(2);
    assertThat(auditCount("MRP_RUN")).isEqualTo(2);
  }

  @Test
  @DisplayName("BOM 循环使 MRP 运行落 FAILED 且不生成计划订单")
  void cyclicBomFailsRun() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    long companyId = createCompany(admin, "MRP-CY-CO");
    long plantId = createPlant(admin, companyId, "MRP-CY-PL");
    long customerId = createCustomer(admin, "MRP-CY-CUS", 10000);
    long itemA = createItem(admin, "MRP-CY-A", "FINISHED");
    long itemB = createItem(admin, "MRP-CY-B", "FINISHED");
    createBom(admin, companyId, itemA, itemB, "1");
    createBom(admin, companyId, itemB, itemA, "1");
    JsonNode salesOrder =
        performOk(
            authed(
                json(
                    post("/api/sales/orders"),
                    Map.of(
                        "companyId", companyId,
                        "customerId", customerId,
                        "currency", "CNY",
                        "lines", List.of(
                            Map.of(
                                "itemId", itemA,
                                "qty", 2,
                                "uom", "EA",
                                "unitPrice", 50,
                                "discountRate", 0,
                                "taxRate", 0.13)))),
                admin));
    performOk(
        authed(
            json(
                post("/api/sales/orders/" + salesOrder.path("id").asLong() + "/confirm"),
                Map.of("overrideAtp", true, "overrideReason", "MRP 测试放行")),
            admin));

    JsonNode run =
        performOk(
            authed(
                json(
                    post("/api/manufacturing/mrp/runs"),
                    Map.of("companyId", companyId, "plantId", plantId)),
                admin));
    assertThat(run.path("status").asText()).isEqualTo("FAILED");
    assertThat(run.path("errorMessage").asText()).contains("循环");
    assertThat(run.path("plannedOrders").size()).isZero();
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM planned_order WHERE run_id = ?",
                Long.class,
                run.path("id").asLong()))
        .isZero();
  }

  private long createBom(
      String token, long companyId, long parent, long component, String qty) throws Exception {
    JsonNode bom =
        performOk(
            authed(
                json(
                    post("/api/manufacturing/boms"),
                    Map.of(
                        "companyId", companyId,
                        "itemId", parent,
                        "version", "V1",
                        "lines", List.of(
                            Map.of("componentItemId", component, "qty", new BigDecimal(qty), "uom", "EA")))),
                token));
    performOk(authed(post("/api/manufacturing/boms/" + bom.path("id").asLong() + "/activate"), token));
    return bom.path("id").asLong();
  }

  private void insertStock(
      long companyId,
      long plantId,
      long warehouseId,
      long locationId,
      long itemId,
      String qty,
      String unitCost) {
    BigDecimal quantity = new BigDecimal(qty);
    BigDecimal cost = new BigDecimal(unitCost);
    jdbcTemplate.update(
        "INSERT INTO inventory_stock (company_id, plant_id, warehouse_id, item_id, lot_id,"
            + " location_id, qty_on_hand, qty_reserved, qty_frozen, total_value, avg_unit_cost,"
            + " version) VALUES (?, ?, ?, ?, 0, ?, ?, 0, 0, ?, ?, 0)",
        companyId,
        plantId,
        warehouseId,
        itemId,
        locationId,
        quantity,
        quantity.multiply(cost),
        cost);
  }

  private long createCompany(String token, String code) throws Exception {
    performOk(
        authed(
            json(
                post("/api/masterdata/companies"),
                Map.of(
                    "code", code, "name", "MRP 公司 " + code, "baseCurrency", "CNY", "country", "CN")),
            token));
    return idOf("company", code);
  }

  private long createPlant(String token, long companyId, String code) throws Exception {
    performOk(
        authed(
            json(
                post("/api/masterdata/plants"),
                Map.of("companyId", companyId, "code", code, "name", "MRP 工厂 " + code)),
            token));
    return idOf("plant", code);
  }

  private long createWarehouse(String token, long plantId, String code) throws Exception {
    performOk(
        authed(
            json(
                post("/api/masterdata/warehouses"),
                Map.of(
                    "plantId", plantId,
                    "code", code,
                    "name", "MRP 仓库 " + code,
                    "warehouseType", "STANDARD")),
            token));
    return idOf("warehouse", code);
  }

  private long createLocation(String token, long warehouseId, String code) throws Exception {
    performOk(
        authed(
            json(
                post("/api/masterdata/warehouses/" + warehouseId + "/locations"),
                Map.of("code", code, "name", "库位 " + code)),
            token));
    return jdbcTemplate.queryForObject(
        "SELECT id FROM warehouse_location WHERE code = ?", Long.class, code);
  }

  private long createItem(String token, String code, String itemType) throws Exception {
    performOk(
        authed(
            json(
                post("/api/masterdata/items"),
                Map.of(
                    "code", code,
                    "name", "MRP 物料 " + code,
                    "itemType", itemType,
                    "baseUom", "EA",
                    "lotControlled", false,
                    "serialControlled", false,
                    "valuationMethod", "AVCO")),
            token));
    return idOf("item", code);
  }

  private long createCustomer(String token, String code, int creditLimit) throws Exception {
    performOk(
        authed(
            json(
                post("/api/masterdata/customers"),
                Map.of(
                    "code", code,
                    "name", "MRP 客户 " + code,
                    "currency", "CNY",
                    "paymentTerms", "NET30",
                    "creditLimit", creditLimit)),
            token));
    return idOf("customer", code);
  }

  private long createSupplier(String token, String code) throws Exception {
    performOk(
        authed(
            json(
                post("/api/suppliers"),
                Map.of("code", code, "name", "MRP 供应商 " + code, "category", "电子")),
            token));
    return idOf("supplier", code);
  }

  private long idOf(String table, String code) {
    Long id =
        jdbcTemplate.queryForObject(
            "SELECT id FROM " + table + " WHERE code = ?", Long.class, code);
    if (id == null) {
      throw new IllegalStateException(table + " 不存在：" + code);
    }
    return id;
  }

  private long auditCount(String action) {
    Long count =
        jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM audit_log WHERE action = ?", Long.class, action);
    return count == null ? 0 : count;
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
