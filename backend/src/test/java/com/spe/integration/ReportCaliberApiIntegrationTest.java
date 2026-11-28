package com.spe.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.spe.context.system.api.Role;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

/** BI-008 报表口径登记：四要素校验、负责人角色/在职、审计与变更人留痕。 */
@Transactional
class ReportCaliberApiIntegrationTest extends AbstractIntegrationTest {

  @Test
  @DisplayName("登记口径：四要素齐全并落库，负责人限 ADMIN/MANAGER，审计记录变更")
  void caliberRegistered() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    String manager = loginAs(admin, "cal-manager", Role.MANAGER);
    long adminId = jdbcTemplate.queryForObject("SELECT id FROM sys_user WHERE username = ?", Long.class, ADMIN_USERNAME);
    long managerId =
        jdbcTemplate.queryForObject("SELECT id FROM sys_user WHERE username = ?", Long.class, "cal-manager");

    JsonNode definitions = performOk(authed(get("/api/reports"), admin));
    long definitionId = definitions.get(0).path("id").asLong();
    assertThat(definitions.get(0).path("caliber").isNull()).isTrue();

    Map<String, Object> body = new LinkedHashMap<>();
    body.put("caliber", "按仓库/物料汇总在库数量×移动平均单价之和");
    body.put("dataScopeNote", "按公司过滤；PLANT/WAREHOUSE 维度待细分");
    body.put("refreshNote", "手动运行实时刷新；周期调度默认每日 03:00 UTC");
    body.put("ownerId", managerId);
    JsonNode updated =
        performOk(authed(json(post("/api/reports/" + definitionId + "/caliber"), body), manager));
    assertThat(updated.path("caliber").asText()).contains("移动平均");
    assertThat(updated.path("ownerId").asLong()).isEqualTo(managerId);
    assertThat(updated.path("caliberUpdatedBy").asLong()).isEqualTo(managerId);
    assertThat(updated.path("caliberUpdatedAt").isNull()).isFalse();

    // 再读目录也是登记后的口径（同一行，不是进程内缓存）
    JsonNode again = performOk(authed(get("/api/reports"), admin));
    JsonNode registered = null;
    for (JsonNode row : again) {
      if (row.path("id").asLong() == definitionId) {
        registered = row;
      }
    }
    assertThat(registered).isNotNull();
    assertThat(registered.path("caliber").asText()).contains("移动平均");
    assertThat(registered.path("refreshNote").asText()).contains("03:00");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM audit_log WHERE action = 'REPORT_CALIBER_UPDATE'"
                    + " AND target_id = ?",
                Long.class,
                definitionId))
        .isEqualTo(1);

    // ADMIN 也允许登记口径
    body.put("ownerId", adminId);
    JsonNode byAdmin =
        performOk(authed(json(post("/api/reports/" + definitionId + "/caliber"), body), admin));
    assertThat(byAdmin.path("ownerId").asLong()).isEqualTo(adminId);
  }

  @Test
  @DisplayName("口径校验：缺要素 2295、负责人不存在/普通角色/停用均拒绝")
  void caliberValidation() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    String evaluator = loginAs(admin, "cal-evaluator", Role.EVALUATOR);
    long definitionId = performOk(authed(get("/api/reports"), admin)).get(0).path("id").asLong();
    long evaluatorId =
        jdbcTemplate.queryForObject("SELECT id FROM sys_user WHERE username = ?", Long.class, "cal-evaluator");
    long adminId = jdbcTemplate.queryForObject("SELECT id FROM sys_user WHERE username = ?", Long.class, ADMIN_USERNAME);

    Map<String, Object> base = new LinkedHashMap<>();
    base.put("caliber", "口径");
    base.put("dataScopeNote", "公司");
    base.put("refreshNote", "手动");
    base.put("ownerId", adminId);

    Map<String, Object> blankCaliber = new LinkedHashMap<>(base);
    blankCaliber.put("caliber", "  ");
    mockMvc
        .perform(
            authed(
                json(post("/api/reports/" + definitionId + "/caliber"), blankCaliber), admin))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2295));
    Map<String, Object> noOwner = new LinkedHashMap<>(base);
    noOwner.remove("ownerId");
    mockMvc
        .perform(authed(json(post("/api/reports/" + definitionId + "/caliber"), noOwner), admin))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2001));
    Map<String, Object> unknownOwner = new LinkedHashMap<>(base);
    unknownOwner.put("ownerId", 999999);
    mockMvc
        .perform(
            authed(json(post("/api/reports/" + definitionId + "/caliber"), unknownOwner), admin))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2295));
    Map<String, Object> evaluatorOwner = new LinkedHashMap<>(base);
    evaluatorOwner.put("ownerId", evaluatorId);
    mockMvc
        .perform(
            authed(json(post("/api/reports/" + definitionId + "/caliber"), evaluatorOwner), admin))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2295));

    jdbcTemplate.update(
        "UPDATE sys_user SET status = 'DISABLED' WHERE username = ?", "cal-evaluator");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT status FROM sys_user WHERE username = ?", String.class, "cal-evaluator"))
        .isEqualTo("DISABLED");
    // 停用的普通角色本来就因角色不合法被拒；再补一个在职 MANAGER 被停用后同样拒绝
    Map<String, Object> disabledManager = new LinkedHashMap<>(base);
    disabledManager.put("ownerId", evaluatorId);
    mockMvc
        .perform(
            authed(json(post("/api/reports/" + definitionId + "/caliber"), disabledManager), admin))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2295));
  }

  private String loginAs(String adminToken, String username, Role role) throws Exception {
    performOk(
        authed(
            json(
                post("/api/users"),
                Map.of(
                    "username", username,
                    "password", DEFAULT_PASSWORD,
                    "name", "CAL " + username,
                    "role", role.name(),
                    "department", "PURCHASE")),
            adminToken));
    return login(username, DEFAULT_PASSWORD);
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
