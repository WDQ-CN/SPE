package com.spe.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.spe.context.system.api.Role;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

/** E6 通用工作流：定义、实例、角色审批与 SoD（docs/erp/39）。 */
@Transactional
class WorkflowApiIntegrationTest extends AbstractIntegrationTest {

  @Autowired private com.spe.context.workflow.internal.WorkflowService workflowService;

  @Test
  @DisplayName("两节点串行审批、角色守卫、驳回与待办查询")
  void workflowDefinitionAndApproval() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    String manager1 = loginAs(admin, "wf-manager-1", Role.MANAGER);
    String manager2 = loginAs(admin, "wf-manager-2", Role.MANAGER);
    long companyId = createCompany(admin, "WF-CO");

    JsonNode definition =
        performOk(
            authed(
                json(
                    post("/api/workflows/definitions"),
                    Map.of(
                        "code", "PO-APPROVAL",
                        "name", "采购订单审批",
                        "docType", "PURCHASE_ORDER",
                        "versionNo", "V1",
                        "conditionMinAmount", 0,
                        "nodes", List.of(
                            Map.of("name", "采购经理", "approverRole", "MANAGER"),
                            Map.of("name", "复核经理", "approverRole", "MANAGER")))),
                admin));
    long definitionId = definition.path("id").asLong();
    JsonNode active =
        performOk(
            authed(post("/api/workflows/definitions/" + definitionId + "/activate"), admin));
    assertThat(active.path("status").asText()).isEqualTo("ACTIVE");
    assertThat(active.path("nodes").size()).isEqualTo(2);

    JsonNode instance =
        performOk(
            authed(
                json(
                    post("/api/workflows/instances"),
                    Map.of(
                        "companyId", companyId,
                        "docType", "PURCHASE_ORDER",
                        "docId", 9001,
                        "amount", 1000)),
                admin));
    long instanceId = instance.path("id").asLong();
    long task1 = instance.path("tasks").get(0).path("id").asLong();

    mockMvc
        .perform(
            authed(
                json(post("/api/workflows/tasks/" + task1 + "/approve"), Map.of("opinion", "同意")),
                admin))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2261));

    JsonNode afterFirst =
        performOk(
            authed(
                json(post("/api/workflows/tasks/" + task1 + "/approve"), Map.of("opinion", "同意")),
                manager1));
    assertThat(afterFirst.path("currentSeq").asInt()).isEqualTo(2);
    long task2 = afterFirst.path("tasks").get(1).path("id").asLong();
    JsonNode pending =
        performOk(authed(get("/api/workflows/tasks").param("role", "MANAGER"), manager2));
    assertThat(pending).hasSize(1);
    assertThat(pending.get(0).path("id").asLong()).isEqualTo(task2);

    JsonNode approved =
        performOk(
            authed(
                json(post("/api/workflows/tasks/" + task2 + "/approve"), Map.of("opinion", "复核通过")),
                manager2));
    assertThat(approved.path("status").asText()).isEqualTo("APPROVED");

    // 驳回路径：意见必填
    JsonNode second =
        performOk(
            authed(
                json(
                    post("/api/workflows/instances"),
                    Map.of(
                        "companyId", companyId,
                        "docType", "PURCHASE_ORDER",
                        "docId", 9002,
                        "amount", 500)),
                admin));
    long secondTask = second.path("tasks").get(0).path("id").asLong();
    mockMvc
        .perform(
            authed(
                json(post("/api/workflows/tasks/" + secondTask + "/reject"), Map.of()),
                manager1))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2001));
    JsonNode rejected =
        performOk(
            authed(
                json(
                    post("/api/workflows/tasks/" + secondTask + "/reject"),
                    Map.of("opinion", "价格不合理")),
                manager1));
    assertThat(rejected.path("status").asText()).isEqualTo("REJECTED");
  }

  @Test
  @DisplayName("SLA 超时：任务到期后升级到配置角色、写审计，通知按公司范围收敛")
  void slaEscalatesOverdueTask() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    long companyId = createCompany(admin, "WF-SLA-CO");
    long otherCompanyId = createCompany(admin, "WF-SLA-CO-2");
    loginAs(admin, "wf-sla-a", Role.MANAGER);
    loginAs(admin, "wf-sla-b", Role.MANAGER);
    jdbcTemplate.update(
        "UPDATE sys_user SET data_scope = 'COMPANY', data_company_id = ? WHERE username = ?",
        companyId,
        "wf-sla-a");
    jdbcTemplate.update(
        "UPDATE sys_user SET data_scope = 'COMPANY', data_company_id = ? WHERE username = ?",
        otherCompanyId,
        "wf-sla-b");
    JsonNode definition =
        performOk(
            authed(
                json(
                    post("/api/workflows/definitions"),
                    Map.of(
                        "code", "WF-SLA",
                        "name", "SLA 流程",
                        "docType", "PURCHASE_ORDER",
                        "versionNo", "V1",
                        "conditionMinAmount", 0,
                        "nodes", List.of(
                            Map.of(
                                "name", "采购经理",
                                "approverRole", "MANAGER",
                                "slaMinutes", 60,
                                "escalationRole", "MANAGER")))),
                admin));
    long definitionId = definition.path("id").asLong();
    assertThat(definition.path("nodes").get(0).path("slaMinutes").asInt()).isEqualTo(60);
    assertThat(definition.path("nodes").get(0).path("escalationRole").asText())
        .isEqualTo("MANAGER");
    performOk(authed(post("/api/workflows/definitions/" + definitionId + "/activate"), admin));
    JsonNode instance =
        performOk(
            authed(
                json(
                    post("/api/workflows/instances"),
                    Map.of(
                        "companyId", companyId,
                        "docType", "PURCHASE_ORDER",
                        "docId", 9101,
                        "amount", 100)),
                admin));
    long taskId = instance.path("tasks").get(0).path("id").asLong();
    assertThat(instance.path("tasks").get(0).path("dueAt").isNull()).isFalse();

    jdbcTemplate.update(
        "UPDATE workflow_task SET due_at = ? WHERE id = ?",
        LocalDateTime.now(ZoneOffset.UTC).minusMinutes(1),
        taskId);
    int escalated = workflowService.escalateDueTasks(LocalDateTime.now(ZoneOffset.UTC));
    assertThat(escalated).isEqualTo(1);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT approver_role FROM workflow_task WHERE id = ?", String.class, taskId))
        .isEqualTo("MANAGER");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT escalated_at FROM workflow_task WHERE id = ?",
                LocalDateTime.class,
                taskId))
        .isNotNull();
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM audit_log WHERE action = 'WORKFLOW_TASK_ESCALATE'"
                    + " AND target_id = ?",
                Long.class,
                taskId))
        .isEqualTo(1);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM notification WHERE type = 'WORKFLOW_SLA_ESCALATED'",
                Long.class))
        .isPositive();
    // 通知只发给覆盖实例公司的角色用户：同公司经理收到，他公司经理收不到
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM notification WHERE receiver_id = ?"
                    + " AND type = 'WORKFLOW_SLA_ESCALATED'",
                Long.class,
                userIdOf("wf-sla-a")))
        .isEqualTo(1);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM notification WHERE receiver_id = ?"
                    + " AND type = 'WORKFLOW_SLA_ESCALATED'",
                Long.class,
                userIdOf("wf-sla-b")))
        .isZero();
    // 幂等：再次扫描不重复升级
    assertThat(workflowService.escalateDueTasks(LocalDateTime.now(ZoneOffset.UTC))).isZero();
  }

  @Test
  @DisplayName("实例列表/详情/待办/审批按公司数据范围收敛")
  void workflowInstancesRespectDataScope() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    long companyA = createCompany(admin, "WF-SCOPE-A");
    long companyB = createCompany(admin, "WF-SCOPE-B");
    String manager = loginAs(admin, "wf-scope-manager", Role.MANAGER);
    jdbcTemplate.update(
        "UPDATE sys_user SET data_scope = 'COMPANY', data_company_id = ? WHERE username = ?",
        companyA,
        "wf-scope-manager");
    // 重新登录让请求从库里读到刚设置的范围（token 本身不含范围）
    manager = login("wf-scope-manager", DEFAULT_PASSWORD);

    JsonNode definition =
        performOk(
            authed(
                json(
                    post("/api/workflows/definitions"),
                    Map.of(
                        "code", "SCOPE-APPROVAL",
                        "name", "范围审批",
                        "docType", "SCOPE_DOC",
                        "versionNo", "V1",
                        "conditionMinAmount", 0,
                        "nodes", List.of(Map.of("name", "经理", "approverRole", "MANAGER")))),
                admin));
    long definitionId = definition.path("id").asLong();
    performOk(authed(post("/api/workflows/definitions/" + definitionId + "/activate"), admin));
    JsonNode instanceB =
        performOk(
            authed(
                json(
                    post("/api/workflows/instances"),
                    Map.of(
                        "companyId", companyB,
                        "docType", "SCOPE_DOC",
                        "docId", 42,
                        "amount", 100)),
                admin));
    long instanceId = instanceB.path("id").asLong();
    long taskId = instanceB.path("tasks").get(0).path("id").asLong();

    // 列表不指定公司时只返回本公司（A 没有实例），指定 B 直接 4009
    JsonNode page = performOk(authed(get("/api/workflows/instances"), manager));
    assertThat(page.path("total").asLong()).isZero();
    mockMvc
        .perform(
            authed(
                get("/api/workflows/instances").param("companyId", String.valueOf(companyB)),
                manager))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value(4009));
    // 详情、待办、审批与发起都不能越过公司范围
    mockMvc
        .perform(authed(get("/api/workflows/instances/" + instanceId), manager))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value(4009));
    JsonNode tasks =
        performOk(authed(get("/api/workflows/tasks").param("role", "MANAGER"), manager));
    assertThat(tasks).isEmpty();
    mockMvc
        .perform(
            authed(
                json(post("/api/workflows/tasks/" + taskId + "/approve"), Map.of("opinion", "同意")),
                manager))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value(4009));
    mockMvc
        .perform(
            authed(
                json(
                    post("/api/workflows/instances"),
                    Map.of(
                        "companyId", companyB,
                        "docType", "SCOPE_DOC",
                        "docId", 43,
                        "amount", 100)),
                manager))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value(4009));

    // 转办/加签目标也必须覆盖实例公司，否则任务会落到无权审批的人手里永久卡死
    String operator = loginAs(admin, "wf-scope-operator", Role.MANAGER);
    Long managerId =
        jdbcTemplate.queryForObject(
            "SELECT id FROM sys_user WHERE username = ?", Long.class, "wf-scope-manager");
    mockMvc
        .perform(
            authed(
                json(
                    post("/api/workflows/tasks/" + taskId + "/transfer"),
                    Map.of("toUserId", managerId, "reason", "范围校验")),
                operator))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2268));
    mockMvc
        .perform(
            authed(
                json(
                    post("/api/workflows/tasks/" + taskId + "/signatures"),
                    Map.of("userId", managerId, "reason", "范围校验")),
                operator))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2269));
  }

  @Test
  @DisplayName("SLA 升级通知只发给该公司范围内的 MANAGER（跨公司不推送）")
  void slaEscalationNotifiesOnlySameCompanyManagers() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    long companyA = createCompany(admin, "WF-SLA-SCOPE-A");
    long companyB = createCompany(admin, "WF-SLA-SCOPE-B");
    String managerA = loginAs(admin, "wf-sla-scope-a", Role.MANAGER);
    String managerB = loginAs(admin, "wf-sla-scope-b", Role.MANAGER);
    jdbcTemplate.update(
        "UPDATE sys_user SET data_scope = 'COMPANY', data_company_id = ? WHERE username = ?",
        companyA,
        "wf-sla-scope-a");
    jdbcTemplate.update(
        "UPDATE sys_user SET data_scope = 'COMPANY', data_company_id = ? WHERE username = ?",
        companyB,
        "wf-sla-scope-b");
    long managerAId = userIdOf("wf-sla-scope-a");
    long managerBId = userIdOf("wf-sla-scope-b");

    JsonNode definition =
        performOk(
            authed(
                json(
                    post("/api/workflows/definitions"),
                    Map.of(
                        "code", "SLA-SCOPE",
                        "name", "SLA 范围",
                        "docType", "SLA_SCOPE_DOC",
                        "versionNo", "V1",
                        "conditionMinAmount", 0,
                        "nodes", List.of(
                            Map.of(
                                "name", "经理",
                                "approverRole", "MANAGER",
                                "slaMinutes", 30,
                                "escalationRole", "MANAGER")))),
                admin));
    long definitionId = definition.path("id").asLong();
    performOk(authed(post("/api/workflows/definitions/" + definitionId + "/activate"), admin));
    JsonNode instance =
        performOk(
            authed(
                json(
                    post("/api/workflows/instances"),
                    Map.of(
                        "companyId", companyA,
                        "docType", "SLA_SCOPE_DOC",
                        "docId", 5150,
                        "amount", 10)),
                admin));
    long taskId = instance.path("tasks").get(0).path("id").asLong();
    jdbcTemplate.update(
        "UPDATE workflow_task SET due_at = ? WHERE id = ?",
        LocalDateTime.now(ZoneOffset.UTC).minusMinutes(1),
        taskId);
    jdbcTemplate.update(
        "DELETE FROM notification WHERE type = 'WORKFLOW_SLA_ESCALATED'");

    assertThat(workflowService.escalateDueTasks(LocalDateTime.now(ZoneOffset.UTC))).isPositive();
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM notification WHERE type = 'WORKFLOW_SLA_ESCALATED'"
                    + " AND receiver_id = ?",
                Long.class,
                managerAId))
        .as("本公司 MANAGER 应收到 SLA 升级通知")
        .isEqualTo(1L);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM notification WHERE type = 'WORKFLOW_SLA_ESCALATED'"
                    + " AND receiver_id = ?",
                Long.class,
                managerBId))
        .as("他公司 MANAGER 不应收到含单据信息的通知")
        .isZero();
    // 另一家公司自身的待办不受影响，也拿不到这条实例
    assertThat(performOk(authed(get("/api/workflows/instances"), managerB)).path("total").asLong())
        .isZero();
    assertThat(managerA).isNotBlank();
    assertThat(managerB).isNotBlank();
  }

  private String loginAs(String adminToken, String username, Role role) throws Exception {
    performOk(
        authed(
            json(
                post("/api/users"),
                Map.of(
                    "username", username,
                    "password", DEFAULT_PASSWORD,
                    "name", "WF 用例账号",
                    "role", role.name(),
                    "department", "PURCHASE")),
            adminToken));
    return login(username, DEFAULT_PASSWORD);
  }

  private long createCompany(String token, String code) throws Exception {
    performOk(
        authed(
            json(
                post("/api/masterdata/companies"),
                Map.of("code", code, "name", "WF 公司 " + code, "baseCurrency", "CNY", "country", "CN")),
            token));
    Long id =
        jdbcTemplate.queryForObject("SELECT id FROM company WHERE code = ?", Long.class, code);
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
    return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8)).path("data");
  }
}
