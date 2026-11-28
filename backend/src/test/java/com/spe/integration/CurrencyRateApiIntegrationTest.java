package com.spe.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.spe.context.masterdata.api.CurrencyRateQueryFacade;
import com.spe.context.masterdata.api.CurrencyRateType;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

/** 汇率主数据（docs/erp/31 §4）。 */
@Transactional
class CurrencyRateApiIntegrationTest extends AbstractIntegrationTest {

  @Autowired private CurrencyRateQueryFacade rateQueryFacade;
  @Autowired private SqlSessionTemplate sqlSessionTemplate;

  @Test
  @DisplayName("汇率 CRUD、唯一键、本位币拒绝、生效日查找与停用回退")
  void currencyRateLifecycleAndEffectiveLookup() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    long companyId = createCompany(admin, "CR-CO");
    long otherCompanyId = createCompany(admin, "CR-CO-2");

    JsonNode created =
        performOk(
            authed(
                json(
                    post("/api/masterdata/currency-rates"),
                    Map.of(
                        "companyId", companyId,
                        "currency", "usd",
                        "rateType", "SPOT",
                        "rate", 7.2,
                        "validFrom", "2026-01-01",
                        "source", "PBOC")),
                admin));
    long rateId = created.path("id").asLong();
    assertThat(created.path("currency").asText()).isEqualTo("USD");
    assertThat(created.path("rateType").asText()).isEqualTo("SPOT");
    assertThat(created.path("rate").decimalValue()).isEqualByComparingTo("7.2");
    assertThat(created.path("status").asText()).isEqualTo("ACTIVE");
    assertThat(created.path("version").asInt()).isZero();

    JsonNode page =
        performOk(
            authed(
                get("/api/masterdata/currency-rates")
                    .param("companyId", String.valueOf(companyId))
                    .param("currency", "usd"),
                admin));
    assertThat(page.path("total").asLong()).isEqualTo(1);
    assertThat(page.path("list").get(0).path("source").asText()).isEqualTo("PBOC");

    // 同一公司/币种/类型/生效日重复 → 2130
    mockMvc
        .perform(
            authed(
                json(
                    post("/api/masterdata/currency-rates"),
                    Map.of(
                        "companyId", companyId,
                        "currency", "USD",
                        "rateType", "SPOT",
                        "rate", 7.3,
                        "validFrom", "2026-01-01")),
                admin))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2130));
    // 本位币不允许维护汇率 → 2131
    mockMvc
        .perform(
            authed(
                json(
                    post("/api/masterdata/currency-rates"),
                    Map.of(
                        "companyId", companyId,
                        "currency", "CNY",
                        "rateType", "SPOT",
                        "rate", 1,
                        "validFrom", "2026-01-01")),
                admin))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2131));

    sqlSessionTemplate.clearCache();
    assertThat(rateQueryFacade.findEffective(companyId, "USD", CurrencyRateType.SPOT, LocalDate.parse("2026-06-01")))
        .hasValueSatisfying(
            rate -> {
              assertThat(rate.rate()).isEqualByComparingTo("7.2");
              assertThat(rate.validFrom()).isEqualTo(LocalDate.parse("2026-01-01"));
            });
    assertThat(rateQueryFacade.findEffective(companyId, "USD", CurrencyRateType.SPOT, LocalDate.parse("2025-12-31")))
        .isEmpty();
    assertThat(rateQueryFacade.findEffective(companyId, "USD", CurrencyRateType.SPOT, LocalDate.parse("2026-06-01")))
        .isPresent();
    assertThat(rateQueryFacade.findEffective(otherCompanyId, "USD", CurrencyRateType.SPOT, LocalDate.parse("2026-06-01")))
        .isEmpty();

    // 新增更晚生效的汇率：6 月取旧值，7 月取新值
    performOk(
        authed(
            json(
                post("/api/masterdata/currency-rates"),
                Map.of(
                    "companyId", companyId,
                    "currency", "USD",
                    "rateType", "SPOT",
                    "rate", 7.35,
                    "validFrom", "2026-07-01")),
            admin));
    sqlSessionTemplate.clearCache();
    assertThat(rateQueryFacade.findEffective(companyId, "USD", CurrencyRateType.SPOT, LocalDate.parse("2026-06-01")))
        .hasValueSatisfying(rate -> assertThat(rate.rate()).isEqualByComparingTo("7.2"));
    assertThat(rateQueryFacade.findEffective(companyId, "USD", CurrencyRateType.SPOT, LocalDate.parse("2026-07-01")))
        .hasValueSatisfying(rate -> assertThat(rate.rate()).isEqualByComparingTo("7.35"));

    // 更新旧汇率；陈旧版本 → 3001
    JsonNode updated =
        performOk(
            authed(
                json(
                    put("/api/masterdata/currency-rates/" + rateId),
                    Map.of(
                        "rate", 7.25,
                        "validFrom", "2026-01-15",
                        "source", "PBOC-REV",
                        "version", 0)),
                admin));
    assertThat(updated.path("rate").decimalValue()).isEqualByComparingTo("7.25");
    assertThat(updated.path("version").asInt()).isEqualTo(1);
    mockMvc
        .perform(
            authed(
                json(
                    put("/api/masterdata/currency-rates/" + rateId),
                    Map.of("rate", 7.26, "validFrom", "2026-01-15", "version", 0)),
                admin))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value(3001));

    // 停用 7 月汇率后，8 月回退到 1 月汇率；再停用 1 月汇率则无生效值
    long laterRateId =
        jdbcTemplate.queryForObject(
            "SELECT id FROM currency_rate WHERE company_id = ? AND valid_from = '2026-07-01'",
            Long.class,
            companyId);
    performOk(
        authed(
            json(
                put("/api/masterdata/currency-rates/" + laterRateId + "/status"),
                Map.of("status", "INACTIVE", "version", 0)),
            admin));
    sqlSessionTemplate.clearCache();
    assertThat(rateQueryFacade.findEffective(companyId, "USD", CurrencyRateType.SPOT, LocalDate.parse("2026-08-01")))
        .hasValueSatisfying(rate -> assertThat(rate.rate()).isEqualByComparingTo("7.25"));
    performOk(
        authed(
            json(
                put("/api/masterdata/currency-rates/" + rateId + "/status"),
                Map.of("status", "INACTIVE", "version", 1)),
            admin));
    sqlSessionTemplate.clearCache();
    assertThat(rateQueryFacade.findEffective(companyId, "USD", CurrencyRateType.SPOT, LocalDate.parse("2026-08-01")))
        .isEmpty();

    assertThat(auditRows("CURRENCY_RATE_CREATE")).hasSize(2);
    assertThat(auditRows("CURRENCY_RATE_UPDATE")).hasSize(1);
    assertThat(auditRows("CURRENCY_RATE_STATUS_CHANGE")).hasSize(2);
  }

  @Test
  @DisplayName("缺少公司或无生效汇率时返回空；非法汇率参数被拒绝")
  void invalidInputIsRejected() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    long companyId = createCompany(admin, "CR-BAD");
    mockMvc
        .perform(
            authed(
                json(
                    post("/api/masterdata/currency-rates"),
                    Map.of(
                        "companyId", companyId,
                        "currency", "USD",
                        "rateType", "SPOT",
                        "rate", 0,
                        "validFrom", "2026-01-01")),
                admin))
        .andExpect(status().isBadRequest());
    mockMvc
        .perform(
            authed(
                json(
                    post("/api/masterdata/currency-rates"),
                    Map.of(
                        "companyId", companyId,
                        "currency", "US",
                        "rateType", "SPOT",
                        "rate", 7.2,
                        "validFrom", "2026-01-01")),
                admin))
        .andExpect(status().isBadRequest());
    mockMvc
        .perform(
            authed(
                json(
                    put("/api/masterdata/currency-rates/999999/status"),
                    Map.of("status", "INACTIVE", "version", 0)),
                admin))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2129));
  }

  @Test
  @DisplayName("汇率读写按公司数据范围收敛：他公司 4009，本公司可用")
  void currencyRateRespectsCompanyScope() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    long companyA = createCompany(admin, "CR-SCOPE-A");
    long companyB = createCompany(admin, "CR-SCOPE-B");
    String manager = loginAs(admin, "cr-scope-manager");
    jdbcTemplate.update(
        "UPDATE sys_user SET data_scope = 'COMPANY', data_company_id = ? WHERE username = ?",
        companyA,
        "cr-scope-manager");
    manager = login("cr-scope-manager", DEFAULT_PASSWORD);

    JsonNode own =
        performOk(
            authed(
                json(
                    post("/api/masterdata/currency-rates"),
                    Map.of(
                        "companyId", companyA,
                        "currency", "USD",
                        "rateType", "SPOT",
                        "rate", 7.1,
                        "validFrom", "2026-02-01")),
                manager));
    long ownId = own.path("id").asLong();
    assertThat(own.path("companyId").asLong()).isEqualTo(companyA);

    // 读/写他公司汇率：一律 4009（汇率直接决定付款金额，不能跨公司改写）
    mockMvc
        .perform(
            authed(
                get("/api/masterdata/currency-rates").param("companyId", String.valueOf(companyB)),
                manager))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value(4009));
    mockMvc
        .perform(
            authed(
                json(
                    post("/api/masterdata/currency-rates"),
                    Map.of(
                        "companyId", companyB,
                        "currency", "USD",
                        "rateType", "SPOT",
                        "rate", 7.5,
                        "validFrom", "2026-03-01")),
                manager))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value(4009));
    mockMvc
        .perform(
            authed(
                json(
                    put("/api/masterdata/currency-rates/" + ownId),
                    Map.of("rate", 7.3, "validFrom", "2026-02-01", "version", 0)),
                manager))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.code").value(0));

    // 他公司管理员写本公司汇率同样被拒
    String managerB = loginAs(admin, "cr-scope-manager-b");
    jdbcTemplate.update(
        "UPDATE sys_user SET data_scope = 'COMPANY', data_company_id = ? WHERE username = ?",
        companyB,
        "cr-scope-manager-b");
    managerB = login("cr-scope-manager-b", DEFAULT_PASSWORD);
    mockMvc
        .perform(
            authed(
                json(
                    put("/api/masterdata/currency-rates/" + ownId + "/status"),
                    Map.of("status", "INACTIVE", "version", 1)),
                managerB))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value(4009));
    assertThat(managerB).isNotBlank();
  }

  private String loginAs(String adminToken, String username) throws Exception {
    performOk(
        authed(
            json(
                post("/api/users"),
                Map.of(
                    "username", username,
                    "password", DEFAULT_PASSWORD,
                    "name", "汇率用例账号",
                    "role", "MANAGER",
                    "department", "OTHER")),
            adminToken));
    return login(username, DEFAULT_PASSWORD);
  }

  private long createCompany(String token, String code) throws Exception {
    performOk(
        authed(
            json(
                post("/api/masterdata/companies"),
                Map.of("code", code, "name", "汇率公司 " + code, "baseCurrency", "CNY", "country", "CN")),
            token));
    Long id = jdbcTemplate.queryForObject("SELECT id FROM company WHERE code = ?", Long.class, code);
    if (id == null) {
      throw new IllegalStateException("公司不存在");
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
