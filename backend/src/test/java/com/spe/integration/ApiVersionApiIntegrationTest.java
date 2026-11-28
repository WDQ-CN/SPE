package com.spe.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

/** API 版本别名（docs/erp/40 INT-005）：v1 可登录、访问受保护资源且仍受鉴权约束。 */
class ApiVersionApiIntegrationTest extends AbstractIntegrationTest {

  @Test
  @DisplayName("/api/v1 与 /api 等价：登录、受保护资源、响应头与 401 语义")
  void versionedAliasMatchesUnversionedApi() throws Exception {
    MvcResult login =
        mockMvc
            .perform(
                post("/api/v1/auth/login")
                    .contentType("application/json")
                    .content(objectMapper.writeValueAsString(
                        Map.of("username", ADMIN_USERNAME, "password", ADMIN_PASSWORD))))
            .andExpect(status().isOk())
            .andExpect(header().string("X-API-Version", "v1"))
            .andExpect(jsonPath("$.code").value(0))
            .andReturn();
    String token =
        objectMapper
            .readTree(login.getResponse().getContentAsString(StandardCharsets.UTF_8))
            .path("data")
            .path("token")
            .asText();
    assertThat(token).isNotBlank();

    mockMvc
        .perform(
            get("/api/v1/users")
                .param("page", "1")
                .param("size", "1")
                .header("Authorization", "Bearer " + token))
        .andExpect(status().isOk())
        .andExpect(header().string("X-API-Version", "v1"))
        .andExpect(jsonPath("$.code").value(0))
        .andExpect(jsonPath("$.data.total").exists());

    mockMvc
        .perform(get("/api/users").param("page", "1").param("size", "1").header("Authorization", "Bearer " + token))
        .andExpect(status().isOk())
        .andExpect(header().string("X-API-Version", "v1"));

    mockMvc
        .perform(get("/api/v1/users").param("page", "1").param("size", "1"))
        .andExpect(status().isUnauthorized())
        .andExpect(header().string("X-API-Version", "v1"))
        .andExpect(jsonPath("$.code").value(1001));
  }
}
