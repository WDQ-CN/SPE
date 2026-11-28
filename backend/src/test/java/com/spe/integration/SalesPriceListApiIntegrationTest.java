package com.spe.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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

/** E3 销售：价目表取价与底价守卫（docs/erp/35）。 */
@Transactional
class SalesPriceListApiIntegrationTest extends AbstractIntegrationTest {

  @Test
  @DisplayName("有效销售价可查；报价/订单单价低于价目表返回 2519，等于价目表通过")
  void salesPriceListFloor() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    long companyId = createCompany(admin, "SPL-CO");
    long customerId = createCustomer(admin, "SPL-CUS");
    long itemId = createItem(admin, "SPL-IT");
    long priceListId = createPriceList(admin, "SPL-PL", "SALES", "2020-01-01");
    addPriceLine(admin, priceListId, itemId, 100, "2020-01-01");

    JsonNode lookup =
        performOk(
            authed(
                get("/api/sales/prices")
                    .param("itemId", String.valueOf(itemId))
                    .param("uom", "EA")
                    .param("qty", "1")
                    .param("currency", "CNY"),
                admin));
    assertThat(lookup.path("found").asBoolean()).isTrue();
    assertThat(lookup.path("price").decimalValue()).isEqualByComparingTo("100");

    mockMvc
        .perform(
            authed(
                json(
                    post("/api/sales/orders"),
                    Map.of(
                        "companyId", companyId,
                        "customerId", customerId,
                        "currency", "CNY",
                        "lines", List.of(
                            Map.of("itemId", itemId, "qty", 1, "uom", "EA", "unitPrice", 90)))),
                admin))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2519));

    JsonNode order =
        performOk(
            authed(
                json(
                    post("/api/sales/orders"),
                    Map.of(
                        "companyId", companyId,
                        "customerId", customerId,
                        "currency", "CNY",
                        "lines", List.of(
                            Map.of("itemId", itemId, "qty", 1, "uom", "EA", "unitPrice", 100)))),
                admin));
    assertThat(order.path("status").asText()).isEqualTo("DRAFT");

    mockMvc
        .perform(
            authed(
                json(
                    post("/api/sales/quotes"),
                    Map.of(
                        "companyId", companyId,
                        "customerId", customerId,
                        "currency", "CNY",
                        "validUntil", LocalDate.now().plusDays(30).toString(),
                        "lines", List.of(
                            Map.of("itemId", itemId, "qty", 1, "uom", "EA", "unitPrice", 90)))),
                admin))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2519));
  }

  private long createPriceList(String token, String code, String type, String from)
      throws Exception {
    performOk(
        authed(
            json(
                post("/api/masterdata/price-lists"),
                Map.of("code", code, "listType", type, "currency", "CNY", "validFrom", from)),
            token));
    Long id = jdbcTemplate.queryForObject("SELECT id FROM price_list WHERE code = ?", Long.class, code);
    if (id == null) {
      throw new IllegalStateException("价格表不存在：" + code);
    }
    return id;
  }

  private void addPriceLine(
      String token, long priceListId, long itemId, int price, String from) throws Exception {
    Map<String, Object> line = new LinkedHashMap<>();
    line.put("itemId", itemId);
    line.put("uom", "EA");
    line.put("minQty", 0);
    line.put("price", price);
    line.put("taxIncluded", false);
    line.put("validFrom", from);
    performOk(
        authed(
            json(post("/api/masterdata/price-lists/" + priceListId + "/lines"), line),
            token));
  }

  private long createCompany(String token, String code) throws Exception {
    performOk(
        authed(
            json(
                post("/api/masterdata/companies"),
                Map.of("code", code, "name", "价目公司 " + code, "baseCurrency", "CNY", "country", "CN")),
            token));
    return idOf("company", code);
  }

  private long createCustomer(String token, String code) throws Exception {
    performOk(
        authed(
            json(
                post("/api/masterdata/customers"),
                Map.of(
                    "code", code,
                    "name", "价目客户 " + code,
                    "currency", "CNY",
                    "paymentTerms", "NET30",
                    "creditLimit", 100000)),
            token));
    return idOf("customer", code);
  }

  private long createItem(String token, String code) throws Exception {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("code", code);
    body.put("name", "价目物料 " + code);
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
