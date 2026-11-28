package com.spe.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.spe.common.web.BizException;
import com.spe.common.web.ErrorCode;
import com.spe.context.procurement.api.ProcurementBudgetGuard;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;

/**
 * 预算占用并发（06 §8）：两个 PO 同时审批时，预算行锁 + 条件 UPDATE 只能成功一个；
 * override 场景两个都成功但明确记录超支。
 *
 * <p>本类刻意不加 {@code @Transactional}：两个线程要各自真实提交事务，才能验证行锁。
 */
class BudgetConcurrencyIntegrationTest extends AbstractIntegrationTest {

  @Autowired private ProcurementBudgetGuard budgetGuard;

  /** 非事务测试会把公司/预算/审计真实落库；清理干净，避免污染全局计数型断言。 */
  @AfterEach
  void cleanupCommittedData() {
    List<Long> companyIds =
        jdbcTemplate.queryForList(
            "SELECT id FROM company WHERE code = 'BUD-RACE-CO'", Long.class);
    if (companyIds.isEmpty()) {
      return;
    }
    long companyId = companyIds.get(0);
    List<Long> budgetIds =
        jdbcTemplate.queryForList(
            "SELECT id FROM budget WHERE company_id = ?", Long.class, companyId);
    jdbcTemplate.update(
        "DELETE FROM budget_commitment WHERE budget_id IN"
            + " (SELECT id FROM budget WHERE company_id = ?)",
        companyId);
    jdbcTemplate.update("DELETE FROM budget WHERE company_id = ?", companyId);
    jdbcTemplate.update(
        "DELETE FROM audit_log WHERE target_type = 'COMPANY' AND target_id = ?", companyId);
    for (Long budgetId : budgetIds) {
      jdbcTemplate.update(
          "DELETE FROM audit_log WHERE target_type = 'BUDGET' AND target_id = ?", budgetId);
    }
    jdbcTemplate.update("DELETE FROM company WHERE id = ?", companyId);
  }

  @Test
  @DisplayName("并发占用：700+700 对 1000 预算只能成功一个；override 两个都成功")
  void concurrentCommitmentsRespectBudget() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    long companyId = createCompany(admin, "BUD-RACE-CO");
    LocalDate today = LocalDate.now(ZoneOffset.UTC);
    createBudget(admin, companyId, today.getYear(), today.getMonthValue(), 1000);

    List<String> normal = runConcurrent(companyId, 7001, 7002, 700, today, false);
    assertThat(normal).containsExactlyInAnyOrder("OK", "BUDGET_EXCEEDED");
    assertThat(committedOf(companyId, today.getYear(), today.getMonthValue()))
        .isEqualByComparingTo("700.0000");

    LocalDate next = today.plusMonths(1);
    createBudget(admin, companyId, next.getYear(), next.getMonthValue(), 1000);
    List<String> overridden = runConcurrent(companyId, 7003, 7004, 700, next, true);
    assertThat(overridden).containsExactlyInAnyOrder("OK", "OK");
    assertThat(committedOf(companyId, next.getYear(), next.getMonthValue()))
        .isEqualByComparingTo("1400.0000");
  }

  private List<String> runConcurrent(
      long companyId, long poA, long poB, int amount, LocalDate date, boolean override)
      throws Exception {
    ExecutorService pool = Executors.newFixedThreadPool(2);
    CountDownLatch start = new CountDownLatch(1);
    List<Future<String>> futures = new ArrayList<>();
    for (long poId : List.of(poA, poB)) {
      futures.add(
          pool.submit(
              () -> {
                start.await(10, TimeUnit.SECONDS);
                try {
                  budgetGuard.commitPurchaseOrderBudget(
                      companyId, 0, poId, "CNY", new BigDecimal(amount), date, override,
                      override ? "并发超预算特批" : null, 1L);
                  return "OK";
                } catch (BizException ex) {
                  return ex.errorCode() == ErrorCode.BUDGET_EXCEEDED
                      ? "BUDGET_EXCEEDED"
                      : "BIZ_" + ex.errorCode().code();
                }
              }));
    }
    start.countDown();
    List<String> results = new ArrayList<>();
    for (Future<String> future : futures) {
      results.add(future.get(20, TimeUnit.SECONDS));
    }
    pool.shutdownNow();
    return results;
  }

  private BigDecimal committedOf(long companyId, int year, int month) {
    return jdbcTemplate.queryForObject(
        "SELECT committed_amount FROM budget WHERE company_id = ? AND plant_id = 0"
            + " AND fiscal_year = ? AND fiscal_month = ?",
        BigDecimal.class,
        companyId,
        year,
        month);
  }

  private void createBudget(String token, long companyId, int year, int month, int amount)
      throws Exception {
    performOk(
        authed(
            json(
                post("/api/finance/budgets"),
                Map.of(
                    "companyId", companyId,
                    "fiscalYear", year,
                    "fiscalMonth", month,
                    "amount", amount)),
            token));
  }

  private long createCompany(String token, String code) throws Exception {
    performOk(
        authed(
            json(
                post("/api/masterdata/companies"),
                Map.of(
                    "code", code, "name", "预算并发公司 " + code, "baseCurrency", "CNY", "country", "CN")),
            token));
    return jdbcTemplate.queryForObject(
        "SELECT id FROM company WHERE code = ?", Long.class, code);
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
