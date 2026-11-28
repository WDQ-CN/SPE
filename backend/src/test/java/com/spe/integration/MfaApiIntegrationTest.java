package com.spe.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.spe.context.system.internal.security.TotpService;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

/** E6 安全：TOTP MFA 绑定与登录二次挑战（docs/erp/41、SEC-001）。 */
@Transactional
class MfaApiIntegrationTest extends AbstractIntegrationTest {

  @Autowired private TotpService totpService;

  @Test
  @DisplayName("MFA 初始化→启用→登录挑战→错误码拒绝→正确码签发→挑战一次性→停用")
  void mfaEnrollmentAndLoginChallenge() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    JsonNode setup =
        performOk(authed(post("/api/auth/mfa/setup"), admin));
    String secret = setup.path("secret").asText();
    assertThat(secret).isNotBlank();
    assertThat(setup.path("otpauthUri").asText()).startsWith("otpauth://totp/");

    performOk(
        authed(
            json(post("/api/auth/mfa/enable"), Map.of("code", code(secret))),
            admin));

    JsonNode login =
        performOk(
            json(
                post("/api/auth/login"),
                Map.of("username", ADMIN_USERNAME, "password", ADMIN_PASSWORD)));
    assertThat(login.path("mfaRequired").asBoolean()).isTrue();
    assertThat(login.path("token").isNull()).isTrue();
    String challenge = login.path("challengeToken").asText();

    mockMvc
        .perform(
            json(
                post("/api/auth/mfa/verify"),
                Map.of("challengeToken", challenge, "code", "000000")))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value(1006));

    JsonNode verified =
        performOk(
            json(
                post("/api/auth/mfa/verify"),
                Map.of("challengeToken", challenge, "code", code(secret))));
    assertThat(verified.path("token").asText()).isNotBlank();
    String accessToken = verified.path("token").asText();

    mockMvc
        .perform(
            json(
                post("/api/auth/mfa/verify"),
                Map.of("challengeToken", challenge, "code", code(secret))))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value(1005));

    // 停用需要口令 + 当前验证码
    mockMvc
        .perform(
            authed(
                json(
                    post("/api/auth/mfa/disable"),
                    Map.of("password", "WrongPass@1", "code", code(secret))),
                accessToken))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2004));
    performOk(
        authed(
            json(
                post("/api/auth/mfa/disable"),
                Map.of("password", ADMIN_PASSWORD, "code", code(secret))),
            accessToken));

    JsonNode afterDisable =
        performOk(
            json(
                post("/api/auth/login"),
                Map.of("username", ADMIN_USERNAME, "password", ADMIN_PASSWORD)));
    assertThat(afterDisable.path("mfaRequired").asBoolean()).isFalse();
    assertThat(afterDisable.path("token").asText()).isNotBlank();
  }

  private String code(String secret) {
    return totpService.code(secret, Instant.now().getEpochSecond());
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
