package com.spe.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.spe.context.manufacturing.internal.WorkOrderService;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;

/**
 * 并发部分入库（06 §8 第 31 条）：行锁串行化后 6+4 必须都成功，且不会提前置 COMPLETED。
 *
 * <p>本类刻意不加 {@code @Transactional}：两个线程要各自真实提交事务，才能验证行锁与条件
 * UPDATE 的行为；否则都被包在测试事务里，看到的是同一份未提交数据。
 */
class WorkOrderReceiptConcurrencyIntegrationTest extends AbstractIntegrationTest {

  @Autowired private WorkOrderService workOrderService;

  @Test
  @DisplayName("并发 6+4 部分入库：两次都成功，最终 10/COMPLETED，不提前完工")
  void concurrentPartialReceipts() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    long adminId = userIdOf(ADMIN_USERNAME);
    long companyId = createCompany(admin, "RACE-CO");
    long plantId = createPlant(admin, companyId, "RACE-PL");
    long warehouseId = createWarehouse(admin, plantId, "RACE-WH");
    long itemId = createItem(admin, "RACE-ITEM");
    long workCenterId = createWorkCenter(companyId, plantId, "RACE-WC");
    long workOrderId = createInProgressOrder(companyId, plantId, itemId, workCenterId, adminId);
    jdbcTemplate.update(
        "INSERT INTO inventory_lot (lot_no, item_id, status, version) VALUES (?, ?, 'ACTIVE', 0)",
        "RACE-LOT",
        itemId);

    ExecutorService pool = Executors.newFixedThreadPool(2);
    CountDownLatch start = new CountDownLatch(1);
    List<Future<String>> futures = new ArrayList<>();
    for (BigDecimal qty : List.of(new BigDecimal("6"), new BigDecimal("4"))) {
      futures.add(
          pool.submit(
              () -> {
                start.await(10, TimeUnit.SECONDS);
                try {
                  workOrderService.receipt(
                      workOrderId, adminId, warehouseId, 0L, "RACE-LOT", qty);
                  return "OK";
                } catch (RuntimeException ex) {
                  return ex.getClass().getSimpleName() + ": " + ex.getMessage();
                }
              }));
    }
    start.countDown();
    List<String> results = new ArrayList<>();
    for (Future<String> future : futures) {
      results.add(future.get(20, TimeUnit.SECONDS));
    }
    pool.shutdownNow();

    assertThat(results).containsOnly("OK");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT received_qty FROM work_order WHERE id = ?",
                BigDecimal.class,
                workOrderId))
        .isEqualByComparingTo("10.000000");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT status FROM work_order WHERE id = ?", String.class, workOrderId))
        .isEqualTo("COMPLETED");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM production_receipt WHERE work_order_id = ?",
                Long.class,
                workOrderId))
        .isEqualTo(2L);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT COALESCE(SUM(qty_on_hand), 0) FROM inventory_stock"
                    + " WHERE company_id = ? AND item_id = ?",
                BigDecimal.class,
                companyId,
                itemId))
        .isEqualByComparingTo("10.000000");
  }

  private long createCompany(String token, String code) throws Exception {
    performOk(
        authed(
            json(
                post("/api/masterdata/companies"),
                Map.of("code", code, "name", "并发公司 " + code, "baseCurrency", "CNY", "country", "CN")),
            token));
    return jdbcTemplate.queryForObject("SELECT id FROM company WHERE code = ?", Long.class, code);
  }

  private long createPlant(String token, long companyId, String code) throws Exception {
    performOk(
        authed(
            json(
                post("/api/masterdata/plants"),
                Map.of("companyId", companyId, "code", code, "name", "并发工厂 " + code)),
            token));
    return jdbcTemplate.queryForObject("SELECT id FROM plant WHERE code = ?", Long.class, code);
  }

  private long createWarehouse(String token, long plantId, String code) throws Exception {
    performOk(
        authed(
            json(
                post("/api/masterdata/warehouses"),
                Map.of(
                    "plantId", plantId,
                    "code", code,
                    "name", "并发仓库 " + code,
                    "warehouseType", "STANDARD")),
            token));
    return jdbcTemplate.queryForObject("SELECT id FROM warehouse WHERE code = ?", Long.class, code);
  }

  private long createItem(String token, String code) throws Exception {
    performOk(
        authed(
            json(
                post("/api/masterdata/items"),
                Map.of(
                    "code", code,
                    "name", "并发物料 " + code,
                    "itemType", "RAW",
                    "baseUom", "EA",
                    "valuationMethod", "AVCO")),
            token));
    return jdbcTemplate.queryForObject("SELECT id FROM item WHERE code = ?", Long.class, code);
  }

  private long createWorkCenter(long companyId, long plantId, String code) {
    jdbcTemplate.update(
        "INSERT INTO work_center (company_id, plant_id, code, name, capacity_per_day, status,"
            + " version) VALUES (?, ?, ?, ?, 480, 'ACTIVE', 0)",
        companyId,
        plantId,
        code,
        "并发工作中心 " + code);
    return jdbcTemplate.queryForObject(
        "SELECT id FROM work_center WHERE company_id = ? AND code = ?",
        Long.class,
        companyId,
        code);
  }

  private long createInProgressOrder(
      long companyId, long plantId, long itemId, long workCenterId, long adminId) {
    jdbcTemplate.update(
        "INSERT INTO work_order (order_no, company_id, plant_id, item_id, bom_id, qty, status,"
            + " material_cost, received_qty, version, created_by)"
            + " VALUES (?, ?, ?, ?, 0, 10, 'IN_PROGRESS', 0, 0, 0, ?)",
        "RACE-WO-" + System.nanoTime(),
        companyId,
        plantId,
        itemId,
        adminId);
    Long workOrderId =
        jdbcTemplate.queryForObject(
            "SELECT id FROM work_order WHERE company_id = ? AND item_id = ?"
                + " ORDER BY id DESC LIMIT 1",
            Long.class,
            companyId,
            itemId);
    jdbcTemplate.update(
        "INSERT INTO work_order_operation (work_order_id, op_no, name, work_center_id, status,"
            + " planned_qty, completed_qty, scrap_qty, setup_minutes, run_minutes_per_unit)"
            + " VALUES (?, 10, '装配', ?, 'COMPLETED', 10, 10, 0, 0, 0)",
        workOrderId,
        workCenterId);
    return workOrderId;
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
