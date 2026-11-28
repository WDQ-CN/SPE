package com.spe.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

/** E4 计划：需求预测与 S&OP 供需对比（docs/erp/36、MFG-010）。 */
@Transactional
class DemandForecastApiIntegrationTest extends AbstractIntegrationTest {

  @Test
  @DisplayName("预测 upsert/版本递增；S&OP 汇总可用库存并计算缺口")
  void forecastUpsertAndSopGap() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    long companyId = createCompany(admin, "SOP-CO");
    long plantId = createPlant(admin, companyId, "SOP-PL");
    long warehouseId = createWarehouse(admin, plantId, "SOP-WH");
    long itemId = createItem(admin, "SOP-IT");
    String period = "2026-12";

    JsonNode first =
        performOk(
            authed(
                json(
                    put("/api/manufacturing/forecasts"),
                    Map.of("companyId", companyId, "itemId", itemId, "period", period, "qty", 100)),
                admin));
    assertThat(first.path("qty").decimalValue()).isEqualByComparingTo("100.000000");
    assertThat(first.path("itemCode").asText()).isEqualTo("SOP-IT");

    JsonNode second =
        performOk(
            authed(
                json(
                    put("/api/manufacturing/forecasts"),
                    Map.of("companyId", companyId, "itemId", itemId, "period", period, "qty", 120)),
                admin));
    assertThat(second.path("version").asInt()).isEqualTo(1);

    JsonNode listed =
        performOk(
            authed(
                get("/api/manufacturing/forecasts")
                    .param("companyId", String.valueOf(companyId))
                    .param("period", period),
                admin));
    assertThat(listed.size()).isEqualTo(1);
    assertThat(listed.get(0).path("qty").decimalValue()).isEqualByComparingTo("120.000000");

    mockMvc
        .perform(
            authed(
                json(
                    put("/api/manufacturing/forecasts"),
                    Map.of("companyId", companyId, "itemId", itemId, "period", "2026-13", "qty", 1)),
                admin))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2001));

    insertStock(companyId, plantId, warehouseId, itemId, 50);
    JsonNode sop =
        performOk(
            authed(
                get("/api/manufacturing/sop")
                    .param("companyId", String.valueOf(companyId))
                    .param("period", period),
                admin));
    assertThat(sop.path("totalForecast").decimalValue()).isEqualByComparingTo("120");
    JsonNode row = null;
    for (JsonNode candidate : sop.path("items")) {
      if (candidate.path("itemId").asLong() == itemId) {
        row = candidate;
      }
    }
    assertThat(row).isNotNull();
    assertThat(row.path("availableQty").decimalValue()).isEqualByComparingTo("50");
    assertThat(row.path("supplyQty").decimalValue()).isEqualByComparingTo("50");
    assertThat(row.path("gapQty").decimalValue()).isEqualByComparingTo("70");
    assertThat(row.path("status").asText()).isEqualTo("SHORTAGE");
  }

  private void insertStock(
      long companyId, long plantId, long warehouseId, long itemId, int qty) {
    jdbcTemplate.update(
        "INSERT INTO inventory_stock (company_id, plant_id, warehouse_id, location_id, item_id,"
            + " lot_id, qty_on_hand, qty_reserved, qty_frozen, total_value, avg_unit_cost, version)"
            + " VALUES (?, ?, ?, 0, ?, 0, ?, 0, 0, 0, 0, 0)",
        companyId,
        plantId,
        warehouseId,
        itemId,
        qty);
  }

  private long createCompany(String token, String code) throws Exception {
    performOk(
        authed(
            json(
                post("/api/masterdata/companies"),
                Map.of("code", code, "name", "SOP 公司 " + code, "baseCurrency", "CNY", "country", "CN")),
            token));
    return idOf("company", code);
  }

  private long createPlant(String token, long companyId, String code) throws Exception {
    performOk(
        authed(
            json(post("/api/masterdata/plants"), Map.of("companyId", companyId, "code", code, "name", "SOP 工厂 " + code)),
            token));
    return idOf("plant", code);
  }

  private long createWarehouse(String token, long plantId, String code) throws Exception {
    performOk(
        authed(
            json(
                post("/api/masterdata/warehouses"),
                Map.of("plantId", plantId, "code", code, "name", "SOP 仓库 " + code, "warehouseType", "STANDARD")),
            token));
    return idOf("warehouse", code);
  }

  private long createItem(String token, String code) throws Exception {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("code", code);
    body.put("name", "SOP 物料 " + code);
    body.put("itemType", "FINISHED");
    body.put("baseUom", "EA");
    body.put("valuationMethod", "AVCO");
    performOk(authed(json(post("/api/masterdata/items"), body), token));
    return idOf("item", code);
  }

  private long idOf(String table, String code) {
    Long id = jdbcTemplate.queryForObject("SELECT id FROM " + table + " WHERE code = ?", Long.class, code);
    if (id == null) {
      throw new IllegalStateException(table + " 不存在：" + code);
    }
    return id;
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
