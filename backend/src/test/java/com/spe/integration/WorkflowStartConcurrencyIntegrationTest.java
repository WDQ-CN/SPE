package com.spe.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.spe.context.workflow.internal.WorkflowService;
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
 * 工作流 start 并发（06 §8 第 31 条同族）：count→insert 不是原子操作，V1072 的
 * active_doc_key 唯一键必须保证并发双击只产生一条 RUNNING 实例。
 *
 * <p>本类刻意不加 {@code @Transactional}：两个线程要各自真实提交事务，才能撞到唯一键；
 * 测试数据使用时间戳后缀并在 finally 清理，保证可重复运行。
 */
class WorkflowStartConcurrencyIntegrationTest extends AbstractIntegrationTest {

  @Autowired private WorkflowService workflowService;

  @Test
  @DisplayName("并发发起同一单据：只成功一个，库里只有一条 RUNNING 实例")
  void concurrentStartCreatesSingleRunningInstance() throws Exception {
    String suffix = String.valueOf(System.nanoTime());
    String companyCode = "WF-RACE-" + suffix.substring(Math.max(0, suffix.length() - 8));
    String definitionCode = "WF-RACE-DEF-" + suffix;
    long docId = System.nanoTime();
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    long adminId = userIdOf(ADMIN_USERNAME);
    long companyId = createCompany(admin, companyCode);
    long definitionId = createAndActivateDefinition(admin, definitionCode);

    ExecutorService pool = Executors.newFixedThreadPool(2);
    CountDownLatch start = new CountDownLatch(1);
    List<Future<String>> futures = new ArrayList<>();
    try {
      for (int i = 0; i < 2; i++) {
        futures.add(
            pool.submit(
                () -> {
                  start.await(10, TimeUnit.SECONDS);
                  try {
                    workflowService.start(
                        adminId, companyId, "WF_RACE_DOC", docId, new BigDecimal("100"));
                    return "OK";
                  } catch (RuntimeException ex) {
                    return "FAIL";
                  }
                }));
      }
      start.countDown();
      int ok = 0;
      int failed = 0;
      for (Future<String> future : futures) {
        if ("OK".equals(future.get(20, TimeUnit.SECONDS))) {
          ok++;
        } else {
          failed++;
        }
      }
      assertThat(ok).as("并发双击只允许一次成功").isEqualTo(1);
      assertThat(failed).as("另一个请求必须被唯一键/预检拒绝").isEqualTo(1);
      assertThat(
              jdbcTemplate.queryForObject(
                  "SELECT COUNT(*) FROM workflow_instance WHERE doc_type = 'WF_RACE_DOC'"
                      + " AND doc_id = ? AND status = 'RUNNING'",
                  Long.class,
                  docId))
          .as("同一单据只能有一条 RUNNING 实例")
          .isEqualTo(1L);
      assertThat(
              jdbcTemplate.queryForObject(
                  "SELECT COUNT(*) FROM workflow_task t JOIN workflow_instance i"
                      + " ON i.id = t.instance_id WHERE i.doc_type = 'WF_RACE_DOC'"
                      + " AND i.doc_id = ?",
                  Long.class,
                  docId))
          .as("失败的事务不能留下孤儿任务")
          .isEqualTo(1L);
    } finally {
      pool.shutdownNow();
      jdbcTemplate.update(
          "DELETE t FROM workflow_task t JOIN workflow_instance i ON i.id = t.instance_id"
              + " WHERE i.definition_id = ?",
          definitionId);
      jdbcTemplate.update("DELETE FROM workflow_instance WHERE definition_id = ?", definitionId);
      jdbcTemplate.update("DELETE FROM workflow_node WHERE definition_id = ?", definitionId);
      jdbcTemplate.update("DELETE FROM workflow_definition WHERE id = ?", definitionId);
      jdbcTemplate.update("DELETE FROM company WHERE code = ?", companyCode);
    }
  }

  private long createAndActivateDefinition(String admin, String code) throws Exception {
    JsonNode definition =
        performOk(
            authed(
                json(
                    post("/api/workflows/definitions"),
                    Map.of(
                        "code", code,
                        "name", "并发发起定义",
                        "docType", "WF_RACE_DOC",
                        "versionNo", "V1",
                        "conditionMinAmount", 0,
                        "nodes", List.of(Map.of("name", "经理", "approverRole", "MANAGER")))),
                admin));
    long id = definition.path("id").asLong();
    performOk(authed(post("/api/workflows/definitions/" + id + "/activate"), admin));
    return id;
  }

  private long createCompany(String token, String code) throws Exception {
    performOk(
        authed(
            json(
                post("/api/masterdata/companies"),
                Map.of(
                    "code", code, "name", "工作流并发公司 " + code, "baseCurrency", "CNY", "country", "CN")),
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
