package com.spe.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

/** MFG-010 预测准确率回算：预测 vs 实际发货、MAPE/bias、MISS/EXCESS。 */
@Transactional
class ForecastAccuracyApiIntegrationTest extends AbstractIntegrationTest {

  @Test
  @DisplayName("按物料+月份对齐：MAPE、bias、MISS/EXCESS 与可比行数")
  void accuracyComputesMape() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    long companyId = createCompany(admin, "FA-CO");
    long item1 = createItem(admin, "FA-ITEM-1");
    long item2 = createItem(admin, "FA-ITEM-2");
    long item3 = createItem(admin, "FA-ITEM-3");

    forecast(admin, companyId, item1, "2026-01", 100);
    forecast(admin, companyId, item1, "2026-02", 120);
    forecast(admin, companyId, item2, "2026-01", 50);

    shipment(companyId, item1, "2026-01-15", 80);
    shipment(companyId, item1, "2026-02-10", 120);
    shipment(companyId, item3, "2026-01-20", 40);

    JsonNode view =
        performOk(
            authed(
                get("/api/manufacturing/forecast-accuracy")
                    .param("companyId", String.valueOf(companyId))
                    .param("fromPeriod", "2026-01")
                    .param("toPeriod", "2026-02"),
                admin));
    // 可比行：item1 Jan(0.25)、item1 Feb(0)、item3 Jan MISS(1.0) → MAPE=(0.25+0+1)/3
    assertThat(view.path("comparableRows").asInt()).isEqualTo(3);
    assertThat(view.path("mape").decimalValue()).isEqualByComparingTo("0.4167");
    // bias=(100+120+0 - 80-120-40)/(80+120+40) = -20/240
    assertThat(view.path("bias").decimalValue()).isEqualByComparingTo("-0.0833");
    assertThat(view.path("rows")).hasSize(4);
    JsonNode excess = null;
    JsonNode miss = null;
    for (JsonNode row : view.path("rows")) {
      if ("EXCESS".equals(row.path("status").asText())) {
        excess = row;
      }
      if ("MISS".equals(row.path("status").asText())) {
        miss = row;
      }
    }
    assertThat(excess).isNotNull();
    assertThat(excess.path("actualQty").decimalValue()).isEqualByComparingTo("0");
    assertThat(excess.path("ape").isNull()).isTrue();
    assertThat(miss).isNotNull();
    assertThat(miss.path("ape").decimalValue()).isEqualByComparingTo("1");
  }

  @Test
  @DisplayName("期间倒置返回 2621")
  void invalidPeriodRange() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    long companyId = createCompany(admin, "FA-BAD");
    mockMvc
        .perform(
            authed(
                get("/api/manufacturing/forecast-accuracy")
                    .param("companyId", String.valueOf(companyId))
                    .param("fromPeriod", "2026-03")
                    .param("toPeriod", "2026-01"),
                admin))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2621));
  }

  private void forecast(
      String token, long companyId, long itemId, String period, int qty) throws Exception {
    performOk(
        authed(
            json(
                put("/api/manufacturing/forecasts"),
                Map.of(
                    "companyId", companyId,
                    "itemId", itemId,
                    "period", period,
                    "qty", qty)),
            token));
  }

  /** 直接落发货单+行：预测准确率只关心 item/月份/数量。 */
  private void shipment(long companyId, long itemId, String shippedAt, int qty) {
    jdbcTemplate.update(
        "INSERT INTO sales_shipment (shipment_no, company_id, customer_id, order_id,"
            + " warehouse_id, status, shipped_at, created_by, version)"
            + " VALUES (?, ?, 1, 1, 1, 'SHIPPED', ?, 1, 0)",
        "FA-SHP-" + itemId + "-" + shippedAt,
        companyId,
        java.sql.Timestamp.valueOf(shippedAt + " 08:00:00"));
    Long shipmentId = jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    jdbcTemplate.update(
        "INSERT INTO sales_shipment_line (shipment_id, line_no, order_line_id, item_id,"
            + " lot_no, location_id, qty) VALUES (?, 1, 1, ?, NULL, 0, ?)",
        shipmentId,
        itemId,
        qty);
  }

  private long createCompany(String token, String code) throws Exception {
    performOk(
        authed(
            json(
                post("/api/masterdata/companies"),
                Map.of("code", code, "name", "FA 公司 " + code, "baseCurrency", "CNY", "country", "CN")),
            token));
    Long id = jdbcTemplate.queryForObject("SELECT id FROM company WHERE code = ?", Long.class, code);
    if (id == null) {
      throw new IllegalStateException("公司不存在：" + code);
    }
    return id;
  }

  private long createItem(String token, String code) throws Exception {
    performOk(
        authed(
            json(
                post("/api/masterdata/items"),
                Map.of(
                    "code", code,
                    "name", "FA 物料 " + code,
                    "itemType", "RAW",
                    "baseUom", "EA",
                    "valuationMethod", "AVCO")),
            token));
    Long id = jdbcTemplate.queryForObject("SELECT id FROM item WHERE code = ?", Long.class, code);
    if (id == null) {
      throw new IllegalStateException("物料不存在：" + code);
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
