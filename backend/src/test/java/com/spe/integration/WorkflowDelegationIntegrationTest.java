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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

/** BI-006 委托 / 转办 / 加签：权限收口、公司范围与留痕。 */
@Transactional
class WorkflowDelegationIntegrationTest extends AbstractIntegrationTest {

  @Test
  @DisplayName("委托：代理人看到并处理委托人角色待办，范围外不可见，审批留委托来源")
  void delegateActsWithinDelegationScope() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    long companyId = createCompany(admin, "WF-DEL-CO");
    String manager = loginAs(admin, "wf-del-manager", Role.MANAGER);
    String delegate = loginAs(admin, "wf-del-delegate", Role.EVALUATOR);
    String outsider = loginAs(admin, "wf-del-outsider", Role.MANAGER);
    long delegateId = userId("wf-del-delegate");

    createActiveDefinition(admin, "WF-DEL", List.of(managerNode()));
    JsonNode delegation =
        performOk(
            authed(
                json(
                    post("/api/workflows/delegations"),
                    Map.of(
                        "companyId", companyId,
                        "toUserId", delegateId,
                        "startAt", LocalDateTime.now(ZoneOffset.UTC).minusHours(1),
                        "endAt", LocalDateTime.now(ZoneOffset.UTC).plusHours(2),
                        "reason", "出差授权")),
                manager));
    assertThat(delegation.path("status").asText()).isEqualTo("ACTIVE");
    assertThat(delegation.path("toUserName").asText()).isNotBlank();
    assertThat(performOk(authed(get("/api/workflows/delegations"), manager))).hasSize(1);

    JsonNode instance =
        performOk(
            authed(
                json(
                    post("/api/workflows/instances"),
                    Map.of(
                        "companyId", companyId,
                        "docType", "WF-DEL",
                        "docId", 9301,
                        "amount", 200)),
                admin));
    long taskId = instance.path("tasks").get(0).path("id").asLong();

    // 委托人本人和无关经理都能看到；代理人凭委托也能看到。
    assertThat(performOk(authed(get("/api/workflows/tasks").param("role", "MANAGER"), manager)))
        .hasSize(1);
    assertThat(performOk(authed(get("/api/workflows/tasks").param("role", "MANAGER"), outsider)))
        .hasSize(1);
    JsonNode delegatedTasks =
        performOk(authed(get("/api/workflows/tasks").param("role", "MANAGER"), delegate));
    assertThat(delegatedTasks).hasSize(1);
    assertThat(delegatedTasks.get(0).path("id").asLong()).isEqualTo(taskId);

    JsonNode approved =
        performOk(
            authed(
                json(post("/api/workflows/tasks/" + taskId + "/approve"), Map.of("opinion", "代批")),
                delegate));
    assertThat(approved.path("status").asText()).isEqualTo("APPROVED");
    // 留痕：审批审计里带 delegatedFrom，代理人成为 acted_by。
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM audit_log WHERE action = 'WORKFLOW_TASK_APPROVE'"
                    + " AND target_id = ? AND detail LIKE '%delegatedFrom%'",
                Long.class,
                taskId))
        .isEqualTo(1);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT acted_by FROM workflow_task WHERE id = ?", Long.class, taskId))
        .isEqualTo(delegateId);
  }

  @Test
  @DisplayName("委托限定公司：范围外实例不可见也不能审批")
  void delegationLimitedToCompany() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    long companyA = createCompany(admin, "WF-DEL-A");
    long companyB = createCompany(admin, "WF-DEL-B");
    String manager = loginAs(admin, "wf-del2-manager", Role.MANAGER);
    String delegate = loginAs(admin, "wf-del2-delegate", Role.EVALUATOR);
    long delegateId = userId("wf-del2-delegate");

    createActiveDefinition(admin, "WF-DEL2", List.of(managerNode()));
    performOk(
        authed(
            json(
                post("/api/workflows/delegations"),
                Map.of(
                    "companyId", companyA,
                    "toUserId", delegateId,
                    "startAt", LocalDateTime.now(ZoneOffset.UTC).minusHours(1),
                    "endAt", LocalDateTime.now(ZoneOffset.UTC).plusHours(2),
                    "reason", "只代理 A 公司")),
            manager));

    JsonNode instanceB =
        performOk(
            authed(
                json(
                    post("/api/workflows/instances"),
                    Map.of(
                        "companyId", companyB,
                        "docType", "WF-DEL2",
                        "docId", 9302,
                        "amount", 200)),
                admin));
    long taskB = instanceB.path("tasks").get(0).path("id").asLong();

    assertThat(performOk(authed(get("/api/workflows/tasks").param("role", "MANAGER"), delegate)))
        .isEmpty();
    mockMvc
        .perform(
            authed(
                json(post("/api/workflows/tasks/" + taskB + "/approve"), Map.of("opinion", "越权")),
                delegate))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2261));
  }

  @Test
  @DisplayName("转办：仅被转办人可处理，同角色其他人被拒，原因与审计留痕")
  void transferAssignsSingleAssignee() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    long companyId = createCompany(admin, "WF-TR-CO");
    String from = loginAs(admin, "wf-tr-from", Role.MANAGER);
    String to = loginAs(admin, "wf-tr-to", Role.MANAGER);
    String other = loginAs(admin, "wf-tr-other", Role.MANAGER);
    long toId = userId("wf-tr-to");

    createActiveDefinition(admin, "WF-TR", List.of(managerNode()));
    JsonNode instance =
        performOk(
            authed(
                json(
                    post("/api/workflows/instances"),
                    Map.of(
                        "companyId", companyId,
                        "docType", "WF-TR",
                        "docId", 9303,
                        "amount", 300)),
                admin));
    long taskId = instance.path("tasks").get(0).path("id").asLong();

    mockMvc
        .perform(
            authed(
                json(post("/api/workflows/tasks/" + taskId + "/transfer"), Map.of()),
                from))
        .andExpect(status().isBadRequest());
    JsonNode transferred =
        performOk(
            authed(
                json(
                    post("/api/workflows/tasks/" + taskId + "/transfer"),
                    Map.of("toUserId", toId, "reason", "负责人休假")),
                from));
    assertThat(transferred.path("tasks").get(0).path("assignedUserId").asLong()).isEqualTo(toId);

    mockMvc
        .perform(
            authed(
                json(post("/api/workflows/tasks/" + taskId + "/approve"), Map.of("opinion", "我批")),
                other))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2267));
    JsonNode approved =
        performOk(
            authed(
                json(post("/api/workflows/tasks/" + taskId + "/approve"), Map.of("opinion", "我批")),
                to));
    assertThat(approved.path("status").asText()).isEqualTo("APPROVED");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM audit_log WHERE action = 'WORKFLOW_TASK_TRANSFER'"
                    + " AND target_id = ? AND detail LIKE '%负责人休假%'",
                Long.class,
                taskId))
        .isEqualTo(1);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM notification WHERE type = 'WORKFLOW_TASK_TRANSFERRED'",
                Long.class))
        .isPositive();
  }

  @Test
  @DisplayName("加签：未签前主任务不能通过，签署后放行，发起人不能当加签人")
  void addSignatureBlocksUntilSigned() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    long companyId = createCompany(admin, "WF-SIG-CO");
    String approver = loginAs(admin, "wf-sig-approver", Role.MANAGER);
    String signer = loginAs(admin, "wf-sig-signer", Role.EVALUATOR);
    String starter = loginAs(admin, "wf-sig-starter", Role.MANAGER);
    long signerId = userId("wf-sig-signer");
    long starterId = userId("wf-sig-starter");

    createActiveDefinition(admin, "WF-SIG", List.of(managerNode()));
    JsonNode instance =
        performOk(
            authed(
                json(
                    post("/api/workflows/instances"),
                    Map.of(
                        "companyId", companyId,
                        "docType", "WF-SIG",
                        "docId", 9304,
                        "amount", 400)),
                starter));
    long taskId = instance.path("tasks").get(0).path("id").asLong();

    mockMvc
        .perform(
            authed(
                json(
                    post("/api/workflows/tasks/" + taskId + "/signatures"),
                    Map.of("userId", starterId, "reason", "发起人加签")),
                approver))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value(4004));

    JsonNode withSignature =
        performOk(
            authed(
                json(
                    post("/api/workflows/tasks/" + taskId + "/signatures"),
                    Map.of("userId", signerId, "reason", "需要质量确认")),
                approver));
    assertThat(withSignature.path("tasks").get(0).path("signatures")).hasSize(1);
    assertThat(withSignature.path("tasks").get(0).path("signatures").get(0).path("status").asText())
        .isEqualTo("PENDING");

    mockMvc
        .perform(
            authed(
                json(post("/api/workflows/tasks/" + taskId + "/approve"), Map.of("opinion", "先批")),
                approver))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2265));

    JsonNode signed =
        performOk(
            authed(
                json(
                    post("/api/workflows/tasks/" + taskId + "/signatures/approve"),
                    Map.of("opinion", "质量 OK")),
                signer));
    assertThat(signed.path("tasks").get(0).path("signatures").get(0).path("status").asText())
        .isEqualTo("APPROVED");

    JsonNode approved =
        performOk(
            authed(
                json(post("/api/workflows/tasks/" + taskId + "/approve"), Map.of("opinion", "通过")),
                approver));
    assertThat(approved.path("status").asText()).isEqualTo("APPROVED");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM audit_log WHERE action = 'WORKFLOW_TASK_SIGNATURE_APPROVE'"
                    + " AND target_id = ?",
                Long.class,
                taskId))
        .isEqualTo(1);
  }

  private Map<String, Object> managerNode() {
    Map<String, Object> node = new HashMap<>();
    node.put("name", "经理审批");
    node.put("approverRole", "MANAGER");
    return node;
  }

  private void createActiveDefinition(
      String adminToken, String docType, List<Map<String, Object>> nodes) throws Exception {
    JsonNode definition =
        performOk(
            authed(
                json(
                    post("/api/workflows/definitions"),
                    Map.of(
                        "code", docType + "-DEF",
                        "name", docType + " 流程",
                        "docType", docType,
                        "versionNo", "V1",
                        "conditionMinAmount", 0,
                        "nodes", nodes)),
                adminToken));
    performOk(
        authed(
            post("/api/workflows/definitions/" + definition.path("id").asLong() + "/activate"),
            adminToken));
  }

  private long userId(String username) {
    Long id = jdbcTemplate.queryForObject("SELECT id FROM sys_user WHERE username = ?", Long.class, username);
    if (id == null) {
      throw new IllegalStateException("用户不存在：" + username);
    }
    return id;
  }

  private String loginAs(String adminToken, String username, Role role) throws Exception {
    performOk(
        authed(
            json(
                post("/api/users"),
                Map.of(
                    "username", username,
                    "password", DEFAULT_PASSWORD,
                    "name", "WF BI006 " + username,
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
                Map.of("code", code, "name", "WF BI006 " + code, "baseCurrency", "CNY", "country", "CN")),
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
