package com.spe.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

/** E4 制造：工作中心、工艺路线冻结、按序报工与入库门禁（docs/erp/36，MFG-003/006/009）。 */
@Transactional
class ManufacturingOperationsApiIntegrationTest extends AbstractIntegrationTest {

  @Test
  @DisplayName("工艺路线激活、工单冻结工序、按序报工与未完工禁止入库")
  void routingOperationsAndReporting() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    long companyId = createCompany(admin, "OPS-CO");
    long plantId = createPlant(admin, companyId, "OPS-PL");
    long warehouseId = createWarehouse(admin, plantId, "OPS-WH");
    long component = createItem(admin, "OPS-COMP", "RAW");
    long finished = createItem(admin, "OPS-FG", "FINISHED");
    JsonNode bom =
        performOk(
            authed(
                json(
                    post("/api/manufacturing/boms"),
                    Map.of(
                        "companyId", companyId,
                        "itemId", finished,
                        "version", "V1",
                        "lines", List.of(
                            Map.of("componentItemId", component, "qty", 1, "uom", "EA")))),
                admin));
    performOk(
        authed(
            post("/api/manufacturing/boms/" + bom.path("id").asLong() + "/activate"), admin));

    JsonNode cut = createWorkCenter(admin, companyId, plantId, "OPS-WC-CUT", "下料", 480);
    JsonNode assembly = createWorkCenter(admin, companyId, plantId, "OPS-WC-ASM", "装配", 480);
    JsonNode routing =
        performOk(
            authed(
                json(
                    post("/api/manufacturing/routings"),
                    Map.of(
                        "companyId", companyId,
                        "itemId", finished,
                        "version", "V1",
                        "operations", List.of(
                            Map.of(
                                "opNo", 10,
                                "name", "下料",
                                "workCenterId", cut.path("id").asLong(),
                                "setupMinutes", 30,
                                "runMinutesPerUnit", 2),
                            Map.of(
                                "opNo", 20,
                                "name", "装配",
                                "workCenterId", assembly.path("id").asLong(),
                                "setupMinutes", 10,
                                "runMinutesPerUnit", 3)))),
                admin));
    assertThat(routing.path("status").asText()).isEqualTo("DRAFT");
    JsonNode active =
        performOk(
            authed(
                post("/api/manufacturing/routings/" + routing.path("id").asLong() + "/activate"),
                admin));
    assertThat(active.path("status").asText()).isEqualTo("ACTIVE");
    assertThat(active.path("operations").size()).isEqualTo(2);
    assertThat(active.path("operations").get(0).path("workCenterCode").asText())
        .isEqualTo("OPS-WC-CUT");

    JsonNode workOrder =
        performOk(
            authed(
                json(
                    post("/api/manufacturing/work-orders"),
                    Map.of(
                        "companyId", companyId,
                        "plantId", plantId,
                        "itemId", finished,
                        "bomId", bom.path("id").asLong(),
                        "qty", 10)),
                admin));
    long workOrderId = workOrder.path("id").asLong();
    JsonNode released =
        performOk(
            authed(
                post("/api/manufacturing/work-orders/" + workOrderId + "/release"), admin));
    assertThat(released.path("operations").size()).isEqualTo(2);
    long op1 = released.path("operations").get(0).path("id").asLong();
    long op2 = released.path("operations").get(1).path("id").asLong();
    assertThat(released.path("operations").get(0).path("status").asText()).isEqualTo("PENDING");

    // 前道未完成不能报后道
    report(admin, workOrderId, op2, 1, 0, 5)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2619));
    // 首道报工 6 后工单进入 IN_PROGRESS，但存在未完工工序，不能入库
    JsonNode first =
        performOk(report(admin, workOrderId, op1, 6, 0, 60));
    assertThat(first.path("status").asText()).isEqualTo("IN_PROGRESS");
    assertThat(first.path("operations").get(0).path("completedQty").decimalValue())
        .isEqualByComparingTo("6.000000");
    assertThat(first.path("operations").get(0).path("status").asText())
        .isEqualTo("IN_PROGRESS");
    mockMvc
        .perform(
            authed(
                json(
                    post("/api/manufacturing/work-orders/" + workOrderId + "/receipts"),
                    Map.of("warehouseId", warehouseId, "qty", 10)),
                admin))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2620));
    // 超剩余数量 5 > 4
    report(admin, workOrderId, op1, 5, 0, 10)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2618));
    JsonNode op1Done = performOk(report(admin, workOrderId, op1, 4, 0, 30));
    assertThat(op1Done.path("operations").get(0).path("status").asText())
        .isEqualTo("COMPLETED");
    JsonNode load =
        performOk(
            authed(
                get("/api/manufacturing/work-centers/load")
                    .param("companyId", String.valueOf(companyId))
                    .param("plantId", String.valueOf(plantId)),
                admin));
    assertThat(load.size()).isEqualTo(2);
    java.util.Map<String, JsonNode> loadByCode = new java.util.HashMap<>();
    for (JsonNode row : load) {
      loadByCode.put(row.path("code").asText(), row);
    }
    JsonNode cutLoad = loadByCode.get("OPS-WC-CUT");
    JsonNode assemblyLoad = loadByCode.get("OPS-WC-ASM");
    assertThat(cutLoad.path("openOperations").asLong()).isZero();
    assertThat(cutLoad.path("remainingMinutes").decimalValue())
        .isEqualByComparingTo("0.0000");
    assertThat(assemblyLoad.path("openOperations").asLong()).isEqualTo(1);
    assertThat(assemblyLoad.path("remainingMinutes").decimalValue())
        .isEqualByComparingTo("40.0000");
    JsonNode op2Done = performOk(report(admin, workOrderId, op2, 10, 0, 90));
    assertThat(op2Done.path("operations").get(1).path("status").asText())
        .isEqualTo("COMPLETED");

    // 部分入库：6/10 后仍为 IN_PROGRESS，剩余 4 件可继续入库（防止 MySQL 左到右求值提前置 COMPLETED）
    JsonNode partialReceipt =
        performOk(
            authed(
                json(
                    post("/api/manufacturing/work-orders/" + workOrderId + "/receipts"),
                    Map.of("warehouseId", warehouseId, "qty", 6)),
                admin));
    assertThat(partialReceipt.path("status").asText()).isEqualTo("IN_PROGRESS");
    assertThat(partialReceipt.path("receivedQty").decimalValue())
        .isEqualByComparingTo("6.000000");
    JsonNode received =
        performOk(
            authed(
                json(
                    post("/api/manufacturing/work-orders/" + workOrderId + "/receipts"),
                    Map.of("warehouseId", warehouseId, "qty", 4)),
                admin));
    assertThat(received.path("status").asText()).isEqualTo("COMPLETED");
    assertThat(received.path("receivedQty").decimalValue()).isEqualByComparingTo("10.000000");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM operation_report r"
                    + " JOIN work_order_operation o ON o.id = r.work_order_operation_id"
                    + " WHERE o.work_order_id = ?",
                Long.class,
                workOrderId))
        .isEqualTo(3L);
    Long reportAudits =
        jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM audit_log WHERE action = 'WORK_ORDER_REPORT' AND target_id = ?",
            Long.class,
            workOrderId);
    assertThat(reportAudits).isEqualTo(3L);
  }

  @Test
  @DisplayName("工艺路线校验：工作中心停用/不存在被拒绝，新版本生效停用旧版本")
  void routingValidationAndVersionSwitch() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    long companyId = createCompany(admin, "OPS-V-CO");
    long plantId = createPlant(admin, companyId, "OPS-V-PL");
    long finished = createItem(admin, "OPS-V-FG", "FINISHED");
    JsonNode center = createWorkCenter(admin, companyId, plantId, "OPS-V-WC", "机加", 240);
    long centerId = center.path("id").asLong();

    mockMvc
        .perform(
            authed(
                json(
                    post("/api/manufacturing/work-centers"),
                    Map.of(
                        "companyId", companyId,
                        "plantId", plantId,
                        "code", "OPS-V-WC",
                        "name", "重复编码",
                        "capacityPerDay", 100)),
                admin))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2613));

    performOk(
        authed(
            json(
                put("/api/manufacturing/work-centers/" + centerId + "/status"),
                Map.of("status", "INACTIVE", "version", 0)),
            admin));
    mockMvc
        .perform(
            authed(
                json(
                    post("/api/manufacturing/routings"),
                    Map.of(
                        "companyId", companyId,
                        "itemId", finished,
                        "operations", List.of(
                            Map.of("opNo", 10, "name", "机加", "workCenterId", centerId)))),
                admin))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2613));

    performOk(
        authed(
            json(
                put("/api/manufacturing/work-centers/" + centerId + "/status"),
                Map.of("status", "ACTIVE", "version", 1)),
            admin));
    JsonNode v1 = createRouting(admin, companyId, finished, centerId, "V1", 10);
    performOk(authed(post("/api/manufacturing/routings/" + v1.path("id").asLong() + "/activate"), admin));
    JsonNode v2 = createRouting(admin, companyId, finished, centerId, "V2", 20);
    performOk(authed(post("/api/manufacturing/routings/" + v2.path("id").asLong() + "/activate"), admin));
    JsonNode page =
        performOk(
            authed(
                get("/api/manufacturing/routings")
                    .param("companyId", String.valueOf(companyId))
                    .param("itemId", String.valueOf(finished))
                    .param("status", "ACTIVE"),
                admin));
    assertThat(page.path("total").asInt()).isEqualTo(1);
    assertThat(page.path("list").get(0).path("id").asLong()).isEqualTo(v2.path("id").asLong());
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT status FROM routing_header WHERE id = ?", String.class, v1.path("id").asLong()))
        .isEqualTo("INACTIVE");
  }

  @Test
  @DisplayName("报工按工作中心费率累计人工成本，完工成本与标准成本差异可查")
  void laborCostAndVariance() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    long companyId = createCompany(admin, "LAB-CO");
    long plantId = createPlant(admin, companyId, "LAB-PL");
    long warehouseId = createWarehouse(admin, plantId, "LAB-WH");
    long component = createItem(admin, "LAB-COMP", "RAW");
    long finished = createItem(admin, "LAB-FG", "FINISHED");
    jdbcTemplate.update("UPDATE item SET standard_cost = 10 WHERE id = ?", finished);
    JsonNode bom =
        performOk(
            authed(
                json(
                    post("/api/manufacturing/boms"),
                    Map.of(
                        "companyId", companyId,
                        "itemId", finished,
                        "version", "V1",
                        "lines", List.of(
                            Map.of("componentItemId", component, "qty", 1, "uom", "EA")))),
                admin));
    performOk(
        authed(
            post("/api/manufacturing/boms/" + bom.path("id").asLong() + "/activate"), admin));
    JsonNode center = createWorkCenter(admin, companyId, plantId, "LAB-WC", "装配", 480, 120);
    JsonNode routing =
        performOk(
            authed(
                json(
                    post("/api/manufacturing/routings"),
                    Map.of(
                        "companyId", companyId,
                        "itemId", finished,
                        "version", "V1",
                        "operations", List.of(
                            Map.of(
                                "opNo", 10,
                                "name", "装配",
                                "workCenterId", center.path("id").asLong(),
                                "setupMinutes", 0,
                                "runMinutesPerUnit", 1)))),
                admin));
    performOk(
        authed(
            post("/api/manufacturing/routings/" + routing.path("id").asLong() + "/activate"),
            admin));
    JsonNode workOrder =
        performOk(
            authed(
                json(
                    post("/api/manufacturing/work-orders"),
                    Map.of(
                        "companyId", companyId,
                        "plantId", plantId,
                        "itemId", finished,
                        "bomId", bom.path("id").asLong(),
                        "qty", 10)),
                admin));
    long workOrderId = workOrder.path("id").asLong();
    JsonNode released =
        performOk(
            authed(
                post("/api/manufacturing/work-orders/" + workOrderId + "/release"), admin));
    long operationId = released.path("operations").get(0).path("id").asLong();
    JsonNode reported = performOk(report(admin, workOrderId, operationId, 10, 0, 60));
    assertThat(reported.path("laborCost").decimalValue()).isEqualByComparingTo("120.0000");

    JsonNode costBefore =
        performOk(authed(get("/api/manufacturing/work-orders/" + workOrderId + "/cost"), admin));
    assertThat(costBefore.path("laborCost").decimalValue()).isEqualByComparingTo("120");
    assertThat(costBefore.path("actualUnitCost").decimalValue()).isEqualByComparingTo("12");
    assertThat(costBefore.path("standardUnitCost").decimalValue()).isEqualByComparingTo("10");
    assertThat(costBefore.path("variancePerUnit").decimalValue()).isEqualByComparingTo("2");
    assertThat(costBefore.path("varianceAmount").decimalValue()).isEqualByComparingTo("0");

    JsonNode received =
        performOk(
            authed(
                json(
                    post("/api/manufacturing/work-orders/" + workOrderId + "/receipts"),
                    Map.of("warehouseId", warehouseId, "qty", 10)),
                admin));
    assertThat(received.path("status").asText()).isEqualTo("COMPLETED");
    assertThat(received.path("receipts").get(0).path("unitCost").decimalValue())
        .isEqualByComparingTo("12");

    JsonNode cost =
        performOk(authed(get("/api/manufacturing/work-orders/" + workOrderId + "/cost"), admin));
    assertThat(cost.path("totalCost").decimalValue()).isEqualByComparingTo("120");
    assertThat(cost.path("varianceAmount").decimalValue()).isEqualByComparingTo("20");
    assertThat(cost.path("status").asText()).isEqualTo("UNFAVORABLE");
  }

  private JsonNode createWorkCenter(
      String token, long companyId, long plantId, String code, String name, int capacity)
      throws Exception {
    return createWorkCenter(token, companyId, plantId, code, name, capacity, 0);
  }

  private JsonNode createWorkCenter(
      String token,
      long companyId,
      long plantId,
      String code,
      String name,
      int capacity,
      int hourlyRate)
      throws Exception {
    return performOk(
        authed(
            json(
                post("/api/manufacturing/work-centers"),
                Map.of(
                    "companyId", companyId,
                    "plantId", plantId,
                    "code", code,
                    "name", name,
                    "capacityPerDay", capacity,
                    "hourlyRate", hourlyRate)),
            token));
  }

  private JsonNode createRouting(
      String token, long companyId, long itemId, long workCenterId, String version, int opNo)
      throws Exception {
    return performOk(
        authed(
            json(
                post("/api/manufacturing/routings"),
                Map.of(
                    "companyId", companyId,
                    "itemId", itemId,
                    "version", version,
                    "operations", List.of(
                        Map.of("opNo", opNo, "name", "机加", "workCenterId", workCenterId)))),
            token));
  }

  private org.springframework.test.web.servlet.ResultActions report(
      String token,
      long workOrderId,
      long operationId,
      int qtyGood,
      int qtyScrap,
      int minutes) throws Exception {
    return mockMvc.perform(
        authed(
            json(
                post(
                    "/api/manufacturing/work-orders/"
                        + workOrderId
                        + "/operations/"
                        + operationId
                        + "/report"),
                Map.of("qtyGood", qtyGood, "qtyScrap", qtyScrap, "minutes", minutes)),
            token));
  }

  private long createCompany(String token, String code) throws Exception {
    performOk(
        authed(
            json(
                post("/api/masterdata/companies"),
                Map.of(
                    "code", code, "name", "OPS 公司 " + code, "baseCurrency", "CNY", "country", "CN")),
            token));
    return jdbcTemplate.queryForObject(
        "SELECT id FROM company WHERE code = ?", Long.class, code);
  }

  private long createPlant(String token, long companyId, String code) throws Exception {
    performOk(
        authed(
            json(
                post("/api/masterdata/plants"),
                Map.of("companyId", companyId, "code", code, "name", "OPS 工厂 " + code)),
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
                    "name", "OPS 仓库 " + code,
                    "warehouseType", "STANDARD")),
            token));
    return jdbcTemplate.queryForObject(
        "SELECT id FROM warehouse WHERE code = ?", Long.class, code);
  }

  private long createItem(String token, String code, String itemType) throws Exception {
    performOk(
        authed(
            json(
                post("/api/masterdata/items"),
                Map.of(
                    "code", code,
                    "name", "OPS 物料 " + code,
                    "itemType", itemType,
                    "baseUom", "EA",
                    "lotControlled", false,
                    "serialControlled", false,
                    "valuationMethod", "AVCO")),
            token));
    return jdbcTemplate.queryForObject(
        "SELECT id FROM item WHERE code = ?", Long.class, code);
  }

  private JsonNode performOk(AbstractMockHttpServletRequestBuilder<?> request) throws Exception {
    return performOk(mockMvc.perform(request));
  }

  private JsonNode performOk(ResultActions actions) throws Exception {
    MvcResult result =
        actions
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(0))
            .andReturn();
    return objectMapper
        .readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8))
        .path("data");
  }
}
