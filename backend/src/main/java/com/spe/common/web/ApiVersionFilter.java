package com.spe.common.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * API 版本兼容（docs/erp/40 INT-005）：`/api/v1/**` 在进入安全链前重写为 `/api/**`，
 * 并对所有 `/api/**` 响应写 `X-API-Version: v1`。
 *
 * <p>重写必须发生在 Spring Security 之前，否则 `/api/v1/**` 会先撞上未认证规则。
 */
public class ApiVersionFilter extends OncePerRequestFilter {

  public static final String VERSION_HEADER = "X-API-Version";
  public static final String VERSION = "v1";
  private static final String VERSIONED_PREFIX = "/api/v1/";
  private static final String API_PREFIX = "/api/";

  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) {
    String path = request.getRequestURI();
    return !path.startsWith("/api/");
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
      throws ServletException, IOException {
    response.setHeader(VERSION_HEADER, VERSION);
    String path = request.getRequestURI();
    if (path.startsWith(VERSIONED_PREFIX)) {
      filterChain.doFilter(new VersionedRequest(request), response);
      return;
    }
    filterChain.doFilter(request, response);
  }

  private static final class VersionedRequest extends HttpServletRequestWrapper {

    private final String rewrittenUri;

    private VersionedRequest(HttpServletRequest request) {
      super(request);
      this.rewrittenUri =
          request.getRequestURI().replaceFirst("^/api/v1/", API_PREFIX);
    }

    @Override
    public String getRequestURI() {
      return rewrittenUri;
    }

    @Override
    public StringBuffer getRequestURL() {
      StringBuffer url = new StringBuffer();
      url.append(getScheme()).append("://").append(getServerName());
      int port = getServerPort();
      if (!(("http".equals(getScheme()) && port == 80)
          || ("https".equals(getScheme()) && port == 443))) {
        url.append(':').append(port);
      }
      url.append(getContextPath()).append(rewrittenUri);
      return url;
    }

    @Override
    public String getServletPath() {
      String servletPath = super.getServletPath();
      if (servletPath != null && servletPath.startsWith(VERSIONED_PREFIX)) {
        return servletPath.replaceFirst("^/api/v1/", API_PREFIX);
      }
      return servletPath;
    }
  }
}
