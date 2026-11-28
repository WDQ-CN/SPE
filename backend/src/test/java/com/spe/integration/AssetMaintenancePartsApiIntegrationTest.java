package com.spe.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

/** PAH-006 首切片：维修备件经库存领用并计入维修成本。 */
@Transactional
class AssetMaintenancePartsApiIntegrationTest extends AbstractIntegrationTest {

  @Test
  @DisplayName("维修领料：出库扣减库存、累计备件成本；完成时只叠加人工成本；取消/超量被拒")
  void issuePartsAndComplete() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    long companyId = createCompany(admin, "AMP-CO");
    long plantId = createPlant(admin, companyId, "AMP-PL");
    long warehouseId = createWarehouse(admin, plantId, "AMP-WH");
    long locationId = createLocation(admin, warehouseId, "AMP-L");
    long itemId = createItem(admin, "AMP-PART");
    configureFinance(companyId);
    long assetId = createActiveAsset(admin, companyId, plantId);
    insertStock(companyId, plantId, warehouseId, locationId, itemId, "10", "25");
    long maintenanceId =
        createMaintenance(admin, assetId);

    JsonNode issued =
        performOk(
            authed(
                json(
                    post("/api/assets/maintenance/" + maintenanceId + "/issues"),
                    Map.of(
                        "warehouseId", warehouseId,
                        "locationId", locationId,
                        "itemId", itemId,
                        "qty", 4)),
                admin));
    assertThat(issued.path("partsCost").decimalValue()).isEqualByComparingTo("100.0000");
    assertThat(issued.path("otherCost").decimalValue()).isEqualByComparingTo("0");
    assertThat(issued.path("cost").decimalValue()).isEqualByComparingTo("100.0000");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT qty_on_hand FROM inventory_stock WHERE company_id = ? AND warehouse_id = ?"
                    + " AND item_id = ? AND lot_id = 0 AND location_id = ?",
                BigDecimal.class,
                companyId,
                warehouseId,
                itemId,
                locationId))
        .isEqualByComparingTo("6.000000");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM inventory_movement WHERE source_type = 'ASSET_MAINTENANCE_ISSUE'"
                    + " AND source_id = ?",
                Long.class,
                maintenanceId))
        .isEqualTo(1);

    JsonNode issues =
        performOk(
            authed(get("/api/assets/maintenance/" + maintenanceId + "/issues"), admin));
    assertThat(issues).hasSize(1);
    assertThat(issues.get(0).path("amount").decimalValue()).isEqualByComparingTo("100");
    assertThat(issues.get(0).path("movementId").asLong()).isPositive();

    performOk(authed(post("/api/assets/maintenance/" + maintenanceId + "/start"), admin));
    JsonNode completed =
        performOk(
            authed(
                json(
                    post("/api/assets/maintenance/" + maintenanceId + "/complete"),
                    Map.of("cost", 30)),
                admin));
    assertThat(completed.path("status").asText()).isEqualTo("COMPLETED");
    assertThat(completed.path("partsCost").decimalValue()).isEqualByComparingTo("100.0000");
    assertThat(completed.path("otherCost").decimalValue()).isEqualByComparingTo("30");
    assertThat(completed.path("cost").decimalValue()).isEqualByComparingTo("130.0000");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM audit_log WHERE action = 'ASSET_MAINTENANCE_ISSUE'"
                    + " AND target_id = ?",
                Long.class,
                maintenanceId))
        .isEqualTo(1);

    // 取消后再领料被拒（2806）
    long canceledId = createMaintenance(admin, assetId);
    performOk(authed(post("/api/assets/maintenance/" + canceledId + "/cancel"), admin));
    mockMvc
        .perform(
            authed(
                json(
                    post("/api/assets/maintenance/" + canceledId + "/issues"),
                    Map.of("warehouseId", warehouseId, "itemId", itemId, "qty", 1)),
                admin))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2806));

    // 超库存被库存上下文拦下（负库存 2301）
    long inProgressId = createMaintenance(admin, assetId);
    performOk(authed(post("/api/assets/maintenance/" + inProgressId + "/start"), admin));
    mockMvc
        .perform(
            authed(
                json(
                    post("/api/assets/maintenance/" + inProgressId + "/issues"),
                    Map.of("warehouseId", warehouseId, "itemId", itemId, "qty", 999)),
                admin))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2301));
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM asset_maintenance_issue WHERE maintenance_id = ?",
                Long.class,
                inProgressId))
        .isZero();
  }

  private long createMaintenance(String admin, long assetId) throws Exception {
    JsonNode maintenance =
        performOk(
            authed(
                json(
                    post("/api/assets/" + assetId + "/maintenance"),
                    Map.of(
                        "maintenanceType", "FAULT",
                        "description", "更换轴承",
                        "plannedDate", LocalDate.now().toString())),
                admin));
    return maintenance.path("id").asLong();
  }

  private long createActiveAsset(String admin, long companyId, long plantId) throws Exception {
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
                Map.of("code", code, "name", "AMP 公司 " + code, "baseCurrency", "CNY", "country", "CN")),
            token));
    return idOf("company", code);
  }

  private long createPlant(String token, long companyId, String code) throws Exception {
    performOk(
        authed(
            json(post("/api/masterdata/plants"), Map.of("companyId", companyId, "code", code, "name", "AMP 工厂 " + code)),
            token));
    return idOf("plant", code);
  }

  private long createWarehouse(String token, long plantId, String code) throws Exception {
    performOk(
        authed(
            json(
                post("/api/masterdata/warehouses"),
                Map.of("plantId", plantId, "code", code, "name", "AMP 仓库 " + code, "warehouseType", "STANDARD")),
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
    Long id =
        jdbcTemplate.queryForObject(
            "SELECT id FROM warehouse_location WHERE code = ?", Long.class, code);
    if (id == null) {
      throw new IllegalStateException("库位不存在：" + code);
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
                    "name", "AMP 物料 " + code,
                    "itemType", "RAW",
                    "baseUom", "EA",
                    "valuationMethod", "AVCO")),
            token));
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
