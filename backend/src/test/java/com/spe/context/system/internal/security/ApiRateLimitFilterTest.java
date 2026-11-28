package com.spe.context.system.internal.security;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.FilterChain;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

/** API 限流（INT-005）：固定窗口、按主体计数、429 契约与免限路径。 */
class ApiRateLimitFilterTest {

  private static final FilterChain NOOP = (request, response) -> {};

  @AfterEach
  void clear() {
    SecurityContextHolder.clearContext();
  }

  @Test
  @DisplayName("超过每分钟上限返回 429 + 1007 + Retry-After")
  void rejectsAfterLimit() throws Exception {
    ApiRateLimitProperties properties = properties(2);
    ApiRateLimitFilter filter = new ApiRateLimitFilter(properties);
    SecurityContextHolder.getContext()
        .setAuthentication(new UsernamePasswordAuthenticationToken("rate-user", null, List.of()));

    MockHttpServletResponse first = call(filter, "/api/users");
    MockHttpServletResponse second = call(filter, "/api/users");
    MockHttpServletResponse third = call(filter, "/api/users");

    assertThat(first.getStatus()).isEqualTo(200);
    assertThat(second.getStatus()).isEqualTo(200);
    assertThat(third.getStatus()).isEqualTo(429);
    assertThat(third.getHeader("Retry-After")).isEqualTo("60");
    assertThat(third.getContentAsString()).contains("\"code\":1007");
  }

  @Test
  @DisplayName("登录与探活不受全局限流影响")
  void skipsLoginAndPing() throws Exception {
    ApiRateLimitFilter filter = new ApiRateLimitFilter(properties(1));
    SecurityContextHolder.getContext()
        .setAuthentication(new UsernamePasswordAuthenticationToken("rate-skip", null, List.of()));

    assertThat(call(filter, "/api/auth/login").getStatus()).isEqualTo(200);
    assertThat(call(filter, "/api/auth/login").getStatus()).isEqualTo(200);
    assertThat(call(filter, "/api/ping").getStatus()).isEqualTo(200);
    assertThat(call(filter, "/api/ping").getStatus()).isEqualTo(200);
  }

  @Test
  @DisplayName("关闭时不计数")
  void disabledFilterPassesThrough() throws Exception {
    ApiRateLimitProperties properties = properties(1);
    properties.setEnabled(false);
    ApiRateLimitFilter filter = new ApiRateLimitFilter(properties);
    SecurityContextHolder.getContext()
        .setAuthentication(new UsernamePasswordAuthenticationToken("rate-off", null, List.of()));

    assertThat(call(filter, "/api/users").getStatus()).isEqualTo(200);
    assertThat(call(filter, "/api/users").getStatus()).isEqualTo(200);
  }

  private static ApiRateLimitProperties properties(int maxPerMinute) {
    ApiRateLimitProperties properties = new ApiRateLimitProperties();
    properties.setMaxPerMinute(maxPerMinute);
    properties.setWindow(Duration.ofMinutes(1));
    return properties;
  }

  private static MockHttpServletResponse call(ApiRateLimitFilter filter, String path)
      throws Exception {
    MockHttpServletRequest request = new MockHttpServletRequest("GET", path);
    MockHttpServletResponse response = new MockHttpServletResponse();
    filter.doFilter(request, response, NOOP);
    return response;
  }
}
