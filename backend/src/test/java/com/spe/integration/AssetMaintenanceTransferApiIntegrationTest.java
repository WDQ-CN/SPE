package com.spe.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

/** E5 资产：维修工单与同公司工厂间转移（docs/erp/38）。 */
@Transactional
class AssetMaintenanceTransferApiIntegrationTest extends AbstractIntegrationTest {

  @Test
  @DisplayName("维修计划→开始→完成/取消；资产转移更新工厂并拒绝跨公司与同厂")
  void maintenanceAndTransferLifecycle() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    long companyId = createCompany(admin, "AST-CO");
    long plant1 = createPlant(admin, companyId, "AST-PL1");
    long plant2 = createPlant(admin, companyId, "AST-PL2");
    long assetId = createActiveAsset(admin, companyId, plant1);

    JsonNode maintenance =
        performOk(
            authed(
                json(
                    post("/api/assets/" + assetId + "/maintenance"),
                    Map.of(
                        "maintenanceType", "FAULT",
                        "description", "主轴异响",
                        "plannedDate", LocalDate.now().plusDays(1).toString())),
                admin));
    long maintenanceId = maintenance.path("id").asLong();
    assertThat(maintenance.path("status").asText()).isEqualTo("PLANNED");
    assertThat(maintenance.path("assetNo").asText()).isNotBlank();

    JsonNode started =
        performOk(authed(post("/api/assets/maintenance/" + maintenanceId + "/start"), admin));
    assertThat(started.path("status").asText()).isEqualTo("IN_PROGRESS");
    JsonNode completed =
        performOk(
            authed(
                json(
                    post("/api/assets/maintenance/" + maintenanceId + "/complete"),
                    Map.of("cost", 88.5)),
                admin));
    assertThat(completed.path("status").asText()).isEqualTo("COMPLETED");
    assertThat(completed.path("cost").decimalValue()).isEqualByComparingTo("88.5000");
    mockMvc
        .perform(
            authed(
                json(
                    post("/api/assets/maintenance/" + maintenanceId + "/complete"),
                    Map.of("cost", 1)),
                admin))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2806));

    JsonNode maintenancePage =
        performOk(
            authed(
                get("/api/assets/maintenance")
                    .param("companyId", String.valueOf(companyId))
                    .param("status", "COMPLETED"),
                admin));
    assertThat(maintenancePage.path("total").asLong()).isEqualTo(1);
    assertThat(maintenancePage.path("list").get(0).path("orderNo").asText())
        .isEqualTo(maintenance.path("orderNo").asText());

    JsonNode canceled =
        performOk(
            authed(
                json(
                    post("/api/assets/" + assetId + "/maintenance"),
                    Map.of("maintenanceType", "PLANNED", "description", "季度保养")),
                admin));
    long canceledId = canceled.path("id").asLong();
    performOk(authed(post("/api/assets/maintenance/" + canceledId + "/cancel"), admin));
    mockMvc
        .perform(authed(post("/api/assets/maintenance/" + canceledId + "/start"), admin))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2806));

    JsonNode transfer =
        performOk(
            authed(
                json(
                    post("/api/assets/" + assetId + "/transfer"),
                    Map.of(
                        "toPlantId", plant2,
                        "transferDate", LocalDate.now().toString(),
                        "reason", "产线调整")),
                admin));
    assertThat(transfer.path("fromPlantId").asLong()).isEqualTo(plant1);
    assertThat(transfer.path("toPlantId").asLong()).isEqualTo(plant2);
    assertThat(transfer.path("toPlantName").asText()).isNotBlank();
    JsonNode asset = performOk(authed(get("/api/assets/" + assetId), admin));
    assertThat(asset.path("plantId").asLong()).isEqualTo(plant2);

    mockMvc
        .perform(
            authed(
                json(
                    post("/api/assets/" + assetId + "/transfer"),
                    Map.of("toPlantId", plant2)),
                admin))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2807));

    long otherCompany = createCompany(admin, "AST-OTHER");
    long crossPlant = createPlant(admin, otherCompany, "AST-CROSS");
    mockMvc
        .perform(
            authed(
                json(
                    post("/api/assets/" + assetId + "/transfer"),
                    Map.of("toPlantId", crossPlant)),
                admin))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2807));

    JsonNode transfers =
        performOk(
            authed(
                get("/api/assets/transfers")
                    .param("companyId", String.valueOf(companyId))
                    .param("assetId", String.valueOf(assetId)),
                admin));
    assertThat(transfers.path("total").asLong()).isEqualTo(1);
  }

  private long createActiveAsset(String admin, long companyId, long plantId) throws Exception {
    configureFinance(companyId);
    JsonNode asset =
        performOk(
            authed(
                json(
                    post("/api/assets"),
                    Map.of(
                        "companyId", companyId,
                        "plantId", plantId,
                        "category", "生产设备",
                        "name", "贴片机",
                        "cost", 1200,
                        "salvageValue", 0,
                        "usefulLifeMonths", 12,
                        "depreciationMethod", "STRAIGHT_LINE")),
                admin));
    long assetId = asset.path("id").asLong();
    performOk(authed(post("/api/assets/" + assetId + "/capitalize"), admin));
    return assetId;
  }

  private void configureFinance(long companyId) {
    long fixedAsset = insertAccount(companyId, "1601", "固定资产", "ASSET");
    long bank = insertAccount(companyId, "1002", "银行存款", "ASSET");
    insertMapping(companyId, "ASSET_CAPITALIZATION", fixedAsset, bank);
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
                Map.of("code", code, "name", "资产公司 " + code, "baseCurrency", "CNY", "country", "CN")),
            token));
    return idOf("company", code);
  }

  private long createPlant(String token, long companyId, String code) throws Exception {
    performOk(
        authed(
            json(post("/api/masterdata/plants"), Map.of("companyId", companyId, "code", code, "name", "资产工厂 " + code)),
            token));
    return idOf("plant", code);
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
