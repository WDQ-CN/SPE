package com.spe.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

/** E2：门户邀请 Token 接受与一次性约束（docs/erp/56 §2）。 */
@Transactional
class SupplierPortalInvitationApiIntegrationTest extends AbstractIntegrationTest {

  @Test
  @DisplayName("邀请 Token 创建、接受、登录与一次性/无效拒绝")
  void acceptInvitation() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    long supplierId = createSupplier(admin, "INV-SUP");
    JsonNode invitation =
        performOk(
            authed(
                post("/api/suppliers/" + supplierId + "/portal-invitation")
                    .param("ttlHours", "24"),
                admin));
    String token = invitation.path("token").asText();
    assertThat(token).isNotBlank();

    JsonNode accepted =
        performOk(
            json(
                post("/api/supplier-portal/invitations/" + token + "/accept"),
                Map.of("loginName", "inv-portal", "password", DEFAULT_PASSWORD)));
    assertThat(accepted.path("supplierId").asLong()).isEqualTo(supplierId);
    assertThat(accepted.path("portalUserId").asLong()).isPositive();

    JsonNode login =
        performOk(
            json(
                post("/api/supplier-portal/auth/login"),
                Map.of("loginName", "inv-portal", "password", DEFAULT_PASSWORD)));
    String accessToken = login.path("accessToken").asText();
    String refreshToken = login.path("refreshToken").asText();
    assertThat(accessToken).isNotBlank();

    // 改密：当前口令错误 2250；成功后旧刷新令牌失效，旧口令不能登录
    mockMvc
        .perform(
            authed(
                json(
                    post("/api/supplier-portal/auth/change-password"),
                    Map.of("currentPassword", "WrongPass@1", "newPassword", "NewPass@12345")),
                accessToken))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2250));
    performOk(
        authed(
            json(
                post("/api/supplier-portal/auth/change-password"),
                Map.of("currentPassword", DEFAULT_PASSWORD, "newPassword", "NewPass@12345")),
            accessToken));
    mockMvc
        .perform(
            json(
                post("/api/supplier-portal/auth/refresh"),
                Map.of("refreshToken", refreshToken)))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value(1001));
    mockMvc
        .perform(
            json(
                post("/api/supplier-portal/auth/login"),
                Map.of("loginName", "inv-portal", "password", DEFAULT_PASSWORD)))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value(1002));
    JsonNode relogin =
        performOk(
            json(
                post("/api/supplier-portal/auth/login"),
                Map.of("loginName", "inv-portal", "password", "NewPass@12345")));
    assertThat(relogin.path("accessToken").asText()).isNotBlank();
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM audit_log WHERE action = 'SUPPLIER_PORTAL_PASSWORD_CHANGE'",
                Long.class))
        .isEqualTo(1L);

    // 同一 Token 不能再次接受
    mockMvc
        .perform(
            json(
                post("/api/supplier-portal/invitations/" + token + "/accept"),
                Map.of("loginName", "inv-portal-2", "password", DEFAULT_PASSWORD)))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value(4007));

    // 无效 Token 同样不可枚举
    mockMvc
        .perform(
            json(
                post("/api/supplier-portal/invitations/not-a-token/accept"),
                Map.of("loginName", "inv-portal-2", "password", DEFAULT_PASSWORD)))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value(4007));
  }

  @Test
  @DisplayName("邀请撤销与重发：旧 Token 失效、新 Token 可用、已接受不可撤销/重发")
  void revokeAndResendInvitation() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    long supplierId = createSupplier(admin, "INV-RS");
    JsonNode created =
        performOk(
            authed(post("/api/suppliers/" + supplierId + "/portal-invitation"), admin));
    String oldToken = created.path("token").asText();

    JsonNode listed =
        performOk(authed(get("/api/suppliers/" + supplierId + "/portal-invitations"), admin));
    assertThat(listed.size()).isEqualTo(1);
    long invitationId = listed.get(0).path("id").asLong();
    assertThat(listed.get(0).path("status").asText()).isEqualTo("PENDING");

    JsonNode revoked =
        performOk(
            authed(post("/api/supplier-portal-invitations/" + invitationId + "/revoke"), admin));
    assertThat(revoked.path("status").asText()).isEqualTo("REVOKED");
    mockMvc
        .perform(
            json(
                post("/api/supplier-portal/invitations/" + oldToken + "/accept"),
                Map.of("loginName", "inv-rs-portal", "password", DEFAULT_PASSWORD)))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value(4007));

    JsonNode resent =
        performOk(
            authed(
                post("/api/supplier-portal-invitations/" + invitationId + "/resend")
                    .param("ttlHours", "24"),
                admin));
    String newToken = resent.path("token").asText();
    assertThat(newToken).isNotBlank().isNotEqualTo(oldToken);

    JsonNode afterResend =
        performOk(authed(get("/api/suppliers/" + supplierId + "/portal-invitations"), admin));
    assertThat(afterResend.size()).isEqualTo(2);
    long newId = afterResend.get(0).path("id").asLong();
    assertThat(afterResend.get(0).path("status").asText()).isEqualTo("PENDING");
    assertThat(afterResend.get(1).path("status").asText()).isEqualTo("REVOKED");

    JsonNode accepted =
        performOk(
            json(
                post("/api/supplier-portal/invitations/" + newToken + "/accept"),
                Map.of("loginName", "inv-rs-portal", "password", DEFAULT_PASSWORD)));
    assertThat(accepted.path("supplierId").asLong()).isEqualTo(supplierId);

    mockMvc
        .perform(
            authed(
                post("/api/supplier-portal-invitations/" + newId + "/resend"), admin))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value(4007));
    mockMvc
        .perform(
            authed(
                post("/api/supplier-portal-invitations/" + newId + "/revoke"), admin))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value(4007));
  }

  private long createSupplier(String token, String code) throws Exception {
    performOk(
        authed(
            json(
                post("/api/suppliers"),
                Map.of("code", code, "name", "INV 供应商 " + code, "category", "电子")),
            token));
    Long id =
        jdbcTemplate.queryForObject("SELECT id FROM supplier WHERE code = ?", Long.class, code);
    if (id == null) {
      throw new IllegalStateException("供应商不存在：" + code);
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