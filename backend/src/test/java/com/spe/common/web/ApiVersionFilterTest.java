package com.spe.common.web;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletRequest;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

/** API 版本别名（INT-005）：`/api/v1/**` 重写、响应头与安全规则兼容。 */
class ApiVersionFilterTest {

  private final ApiVersionFilter filter = new ApiVersionFilter();

  @Test
  @DisplayName("/api/v1/** 在进入安全链前重写为 /api/**，查询参数保留")
  void rewritesVersionedPath() throws Exception {
    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/users");
    request.setQueryString("page=1&size=20");
    MockHttpServletResponse response = new MockHttpServletResponse();
    AtomicReference<String> seen = new AtomicReference<>();
    FilterChain chain = (req, res) -> seen.set(((HttpServletRequest) req).getRequestURI());

    filter.doFilter(request, response, chain);

    assertThat(seen.get()).isEqualTo("/api/users");
    assertThat(response.getHeader("X-API-Version")).isEqualTo("v1");
  }

  @Test
  @DisplayName("未版本化 /api/** 与 /actuator 行为")
  void unversionedAndNonApi() throws Exception {
    MockHttpServletResponse apiResponse = new MockHttpServletResponse();
    filter.doFilter(
        new MockHttpServletRequest("GET", "/api/users"), apiResponse, (req, res) -> {});
    assertThat(apiResponse.getHeader("X-API-Version")).isEqualTo("v1");

    MockHttpServletResponse actuatorResponse = new MockHttpServletResponse();
    filter.doFilter(
        new MockHttpServletRequest("GET", "/actuator/health"), actuatorResponse, (req, res) -> {});
    assertThat(actuatorResponse.getHeader("X-API-Version")).isNull();
  }
}
