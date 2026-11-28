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

/** E3 销售：最低毛利校验与放行（docs/erp/35）。 */
@Transactional
class SalesPriceFloorApiIntegrationTest extends AbstractIntegrationTest {

  @Test
  @DisplayName("低于标准成本底线阻断确认；价格检查返回行明细；填原因放行")
  void priceBelowFloorBlocksConfirmation() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    long companyId = createCompany(admin, "SPF-CO");
    long customerId = createCustomer(admin, "SPF-CUS", 1_000_000);
    long itemId = createItem(admin, "SPF-IT", 100);

    long lowOrder = createOrder(admin, companyId, customerId, itemId, 50);
    JsonNode check =
        performOk(authed(get("/api/sales/orders/" + lowOrder + "/price-check"), admin));
    assertThat(check.path("sufficient").asBoolean()).isFalse();
    assertThat(check.path("violations").size()).isEqualTo(1);
    assertThat(check.path("violations").get(0).path("unitPrice").decimalValue())
        .isEqualByComparingTo("50.0000");
    assertThat(check.path("violations").get(0).path("floorPrice").decimalValue())
        .isEqualByComparingTo("110.0000");

    mockMvc
        .perform(
            authed(
                json(
                    post("/api/sales/orders/" + lowOrder + "/confirm"),
                    Map.of("overrideAtp", true, "overrideReason", "测试放行")),
                admin))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2517));

    mockMvc
        .perform(
            authed(
                json(
                    post("/api/sales/orders/" + lowOrder + "/confirm"),
                    Map.of("overrideAtp", true, "overridePrice", true)),
                admin))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2518));

    JsonNode confirmed =
        performOk(
            authed(
                json(
                    post("/api/sales/orders/" + lowOrder + "/confirm"),
                    Map.of(
                        "overrideAtp", true,
                        "overridePrice", true,
                        "overrideReason", "战略性订单，经销售总监批准")),
                admin));
    assertThat(confirmed.path("status").asText()).isEqualTo("CONFIRMED");

    long highOrder = createOrder(admin, companyId, customerId, itemId, 200);
    JsonNode highCheck =
        performOk(authed(get("/api/sales/orders/" + highOrder + "/price-check"), admin));
    assertThat(highCheck.path("sufficient").asBoolean()).isTrue();
    assertThat(highCheck.path("violations").size()).isZero();
  }

  private long createOrder(
      String token, long companyId, long customerId, long itemId, int price) throws Exception {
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
                            Map.of("itemId", itemId, "qty", 1, "uom", "EA", "unitPrice", price)))),
                token));
    return order.path("id").asLong();
  }

  private long createCompany(String token, String code) throws Exception {
    performOk(
        authed(
            json(
                post("/api/masterdata/companies"),
                Map.of("code", code, "name", "毛利公司 " + code, "baseCurrency", "CNY", "country", "CN")),
            token));
    return idOf("company", "code", code);
  }

  private long createCustomer(String token, String code, int creditLimit) throws Exception {
    performOk(
        authed(
            json(
                post("/api/masterdata/customers"),
                Map.of(
                    "code", code,
                    "name", "毛利客户 " + code,
                    "currency", "CNY",
                    "paymentTerms", "NET30",
                    "creditLimit", creditLimit)),
            token));
    return idOf("customer", "code", code);
  }

  private long createItem(String token, String code, int standardCost) throws Exception {
    performOk(
        authed(
            json(
                post("/api/masterdata/items"),
                Map.of(
                    "code", code,
                    "name", "毛利物料 " + code,
                    "itemType", "FINISHED",
                    "baseUom", "EA",
                    "valuationMethod", "AVCO",
                    "standardCost", standardCost)),
            token));
    return idOf("item", "code", code);
  }

  private long idOf(String table, String column, String value) {
    Long id =
        jdbcTemplate.queryForObject(
            "SELECT id FROM " + table + " WHERE " + column + " = ?", Long.class, value);
    if (id == null) {
      throw new IllegalStateException(table + " 不存在：" + value);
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
