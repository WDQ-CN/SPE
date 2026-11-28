package com.spe.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.spe.context.sales.internal.SalesInvoiceMapper;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * 销售发票收款并发/部分收款（06 §8 第 31 条）。
 *
 * <p>本类不加 {@code @Transactional}：收款是独立事务，且 60% 部分收款必须保持 PARTIAL；
 * 若沿用“先自增 paid_amount、CASE 再读该列”的 SQL，MySQL 左到右求值会把 60% 误判为 PAID。
 */
class SalesInvoicePaymentConcurrencyIntegrationTest extends AbstractIntegrationTest {

  @Autowired private SalesInvoiceMapper invoiceMapper;

  @Test
  @DisplayName("单笔 60% 部分收款保持 PARTIAL；补足后 PAID；超付拒绝")
  void partialPaymentOverHalfStaysPartial() {
    long invoiceId = insertInvoice("PAY-PARTIAL", "1000.0000");
    assertThat(invoiceMapper.increasePaid(invoiceId, money("600"))).isEqualTo(1);
    assertRow(invoiceId, "600.0000", "PARTIAL");
    assertThat(invoiceMapper.increasePaid(invoiceId, money("600"))).isZero();
    assertRow(invoiceId, "600.0000", "PARTIAL");
    assertThat(invoiceMapper.increasePaid(invoiceId, money("400"))).isEqualTo(1);
    assertRow(invoiceId, "1000.0000", "PAID");
    assertThat(invoiceMapper.increasePaid(invoiceId, money("0.0001"))).isZero();
  }

  @Test
  @DisplayName("两笔 50% 收款并发：行锁串行，最终 PAID 且不超付")
  void concurrentHalvesReachPaid() throws Exception {
    long invoiceId = insertInvoice("PAY-RACE", "1000.0000");
    ExecutorService pool = Executors.newFixedThreadPool(2);
    CountDownLatch start = new CountDownLatch(1);
    List<Future<Integer>> futures = new ArrayList<>();
    for (int i = 0; i < 2; i++) {
      futures.add(
          pool.submit(
              () -> {
                start.await(10, TimeUnit.SECONDS);
                return invoiceMapper.increasePaid(invoiceId, money("500"));
              }));
    }
    start.countDown();
    List<Integer> results = new ArrayList<>();
    for (Future<Integer> future : futures) {
      results.add(future.get(20, TimeUnit.SECONDS));
    }
    pool.shutdownNow();
    assertThat(results).containsOnly(1);
    assertRow(invoiceId, "1000.0000", "PAID");
  }

  private long insertInvoice(String invoiceNo, String total) {
    jdbcTemplate.update(
        "INSERT INTO sales_invoice (invoice_no, company_id, customer_id, order_id, currency,"
            + " status, net_amount, tax_amount, total_amount, paid_amount, due_date, version,"
            + " created_by) VALUES (?, 1, 1, 0, 'CNY', 'ISSUED', ?, 0, ?, 0, ?, 0, 0)",
        invoiceNo + "-" + System.nanoTime(),
        money(total),
        money(total),
        java.sql.Date.valueOf(LocalDate.now()));
    return jdbcTemplate.queryForObject(
        "SELECT id FROM sales_invoice WHERE invoice_no LIKE ? ORDER BY id DESC LIMIT 1",
        Long.class,
        invoiceNo + "-%");
  }

  private void assertRow(long invoiceId, String paid, String status) {
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT paid_amount FROM sales_invoice WHERE id = ?", BigDecimal.class, invoiceId))
        .isEqualByComparingTo(paid);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT status FROM sales_invoice WHERE id = ?", String.class, invoiceId))
        .isEqualTo(status);
  }

  private static BigDecimal money(String value) {
    return new BigDecimal(value).setScale(4, java.math.RoundingMode.HALF_UP);
  }
}
