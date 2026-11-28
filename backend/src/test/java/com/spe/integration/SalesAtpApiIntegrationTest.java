package com.spe.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

/** E3 销售 ATP：库存/已确认需求净算、确认阻断与显式放行（docs/erp/35，O2C-002）。 */
@Transactional
class SalesAtpApiIntegrationTest extends AbstractIntegrationTest {

  @Test
  @DisplayName("ATP 按库存减已确认需求净算，不足阻断并可填原因放行")
  void atpCheckAndOverride() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    long companyId = createCompany(admin, "ATP-CO");
    long plantId = createPlant(admin, companyId, "ATP-PL");
    long warehouseId = createWarehouse(admin, plantId, "ATP-WH");
    long locationId = createLocation(admin, warehouseId, "ATP-BIN");
    long customerId = createCustomer(admin, "ATP-CUS", 10000);
    long itemId = createItem(admin, "ATP-IT");
    insertStock(companyId, plantId, warehouseId, locationId, itemId, "100");

    JsonNode first = createOrder(admin, companyId, customerId, itemId, 80);
    long firstId = first.path("id").asLong();
    JsonNode atpBefore =
        performOk(authed(get("/api/sales/orders/" + firstId + "/atp"), admin));
    assertThat(atpBefore.path("sufficient").asBoolean()).isTrue();
    assertThat(atpBefore.path("items").get(0).path("availableQty").decimalValue())
        .isEqualByComparingTo("100");
    assertThat(atpBefore.path("items").get(0).path("shortageQty").decimalValue())
        .isEqualByComparingTo("0");
    JsonNode confirmedFirst =
        performOk(authed(post("/api/sales/orders/" + firstId + "/confirm"), admin));
    assertThat(confirmedFirst.path("status").asText()).isEqualTo("CONFIRMED");

    JsonNode second = createOrder(admin, companyId, customerId, itemId, 30);
    long secondId = second.path("id").asLong();
    JsonNode atpAfter =
        performOk(authed(get("/api/sales/orders/" + secondId + "/atp"), admin));
    assertThat(atpAfter.path("sufficient").asBoolean()).isFalse();
    assertThat(atpAfter.path("items").get(0).path("availableQty").decimalValue())
        .isEqualByComparingTo("20");
    assertThat(atpAfter.path("items").get(0).path("shortageQty").decimalValue())
        .isEqualByComparingTo("10");
    mockMvc
        .perform(authed(post("/api/sales/orders/" + secondId + "/confirm"), admin))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2515));
    mockMvc
        .perform(
            authed(
                json(
                    post("/api/sales/orders/" + secondId + "/confirm"),
                    Map.of("overrideAtp", true)),
                admin))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2516));
    JsonNode overridden =
        performOk(
            authed(
                json(
                    post("/api/sales/orders/" + secondId + "/confirm"),
                    Map.of("overrideAtp", true, "overrideReason", "客户长期合作，允许超卖")),
                admin));
    assertThat(overridden.path("status").asText()).isEqualTo("CONFIRMED");
    String detail =
        jdbcTemplate.queryForObject(
            "SELECT detail FROM audit_log WHERE action = 'SALES_ORDER_CONFIRM'"
                + " AND target_id = ? ORDER BY id DESC LIMIT 1",
            String.class,
            secondId);
    assertThat(detail).contains("atpOverride").contains("客户长期合作");
  }

  private JsonNode createOrder(
      String token, long companyId, long customerId, long itemId, int qty) throws Exception {
    return performOk(
        authed(
            json(
                post("/api/sales/orders"),
                Map.of(
                    "companyId", companyId,
                    "customerId", customerId,
                    "currency", "CNY",
                    "lines", List.of(
                        Map.of(
                            "itemId", itemId,
                            "qty", qty,
                            "uom", "EA",
                            "unitPrice", 100,
                            "discountRate", 0,
                            "taxRate", 0.13)))),
            token));
  }

  private void insertStock(
      long companyId,
      long plantId,
      long warehouseId,
      long locationId,
      long itemId,
      String qty) {
    jdbcTemplate.update(
        "INSERT INTO inventory_stock (company_id, plant_id, warehouse_id, item_id, lot_id,"
            + " location_id, qty_on_hand, qty_reserved, qty_frozen, total_value, avg_unit_cost,"
            + " version) VALUES (?, ?, ?, ?, 0, ?, ?, 0, 0, 1000, 10, 0)",
        companyId,
        plantId,
        warehouseId,
        itemId,
        locationId,
        new java.math.BigDecimal(qty));
  }

  private long createCompany(String token, String code) throws Exception {
    performOk(
        authed(
            json(
                post("/api/masterdata/companies"),
                Map.of(
                    "code", code, "name", "ATP 公司 " + code, "baseCurrency", "CNY", "country", "CN")),
            token));
    return jdbcTemplate.queryForObject(
        "SELECT id FROM company WHERE code = ?", Long.class, code);
  }

  private long createPlant(String token, long companyId, String code) throws Exception {
    performOk(
        authed(
            json(
                post("/api/masterdata/plants"),
                Map.of("companyId", companyId, "code", code, "name", "ATP 工厂 " + code)),
            token));
    return jdbcTemplate.queryForObject(
        "SELECT id FROM plant WHERE code = ?", Long.class, code);
  }

  private long createWarehouse(String token, long plantId, String code) throws Exception {
    performOk(
        authed(
            json(
                post("/api/masterdata/warehouses"),
                Map.of(
                    "plantId", plantId,
                    "code", code,
                    "name", "ATP 仓库 " + code,
                    "warehouseType", "STANDARD")),
            token));
    return jdbcTemplate.queryForObject(
        "SELECT id FROM warehouse WHERE code = ?", Long.class, code);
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

  private long createCustomer(String token, String code, int creditLimit) throws Exception {
    performOk(
        authed(
            json(
                post("/api/masterdata/customers"),
                Map.of(
                    "code", code,
                    "name", "ATP 客户 " + code,
                    "currency", "CNY",
                    "paymentTerms", "NET30",
                    "creditLimit", creditLimit)),
            token));
    return jdbcTemplate.queryForObject(
        "SELECT id FROM customer WHERE code = ?", Long.class, code);
  }

  private long createItem(String token, String code) throws Exception {
    performOk(
        authed(
            json(
                post("/api/masterdata/items"),
                Map.of(
                    "code", code,
                    "name", "ATP 物料 " + code,
                    "itemType", "FINISHED",
                    "baseUom", "EA",
                    "lotControlled", false,
                    "serialControlled", false,
                    "valuationMethod", "AVCO")),
            token));
    return jdbcTemplate.queryForObject(
        "SELECT id FROM item WHERE code = ?", Long.class, code);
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
