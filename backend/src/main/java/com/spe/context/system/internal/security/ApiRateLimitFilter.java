package com.spe.context.system.internal.security;

import com.spe.common.web.ErrorCode;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 全站 API 固定窗口限流（docs/erp/40 INT-005）：已登录按用户名、未登录按来源 IP 计数。
 *
 * <p>登录/探活/健康检查不在此限（登录有独立的口令失败限流，探活需供容器使用）；命中上限返回
 * 429 + `code=1007` + `Retry-After`。进程内实现，单机足够；多实例部署需改为网关或 Redis。
 */
public class ApiRateLimitFilter extends OncePerRequestFilter {

  private final boolean enabled;
  private final int maxPerWindow;
  private final long windowMillis;
  private final int maxEntries;
  private final ConcurrentHashMap<String, Window> windows = new ConcurrentHashMap<>();

  public ApiRateLimitFilter(ApiRateLimitProperties properties) {
    this.enabled = properties.isEnabled();
    this.maxPerWindow = Math.max(1, properties.getMaxPerMinute());
    this.windowMillis = Math.max(1000, properties.getWindow().toMillis());
    this.maxEntries = Math.max(1000, properties.getMaxEntries());
  }

  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) {
    if (!enabled) {
      return true;
    }
    String path = request.getRequestURI();
    boolean apiPath = path.startsWith("/api/") || path.startsWith("/open/v1/");
    return !apiPath
        || path.equals("/api/ping")
        || path.equals("/api/auth/login")
        || path.equals("/api/auth/mfa/verify")
        || path.startsWith("/api/supplier-portal/auth/");
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
      throws ServletException, IOException {
    long now = System.currentTimeMillis();
    if (windows.size() > maxEntries) {
      windows.entrySet().removeIf(entry -> entry.getValue().resetAt <= now);
    }
    Window window =
        windows.compute(
            key(request),
            (ignored, current) -> {
              if (current == null || current.resetAt <= now) {
                return new Window(now + windowMillis, 1);
              }
              current.count++;
              return current;
            });
    if (window.count > maxPerWindow) {
      response.setStatus(ErrorCode.API_RATE_LIMITED.httpStatus().value());
      response.setHeader("Retry-After", String.valueOf(Math.max(1, windowMillis / 1000)));
      response.setContentType("application/json;charset=UTF-8");
      response
          .getWriter()
          .write(
              "{\"code\":"
                  + ErrorCode.API_RATE_LIMITED.code()
                  + ",\"message\":\""
                  + ErrorCode.API_RATE_LIMITED.message()
                  + "\",\"data\":null}");
      return;
    }
    filterChain.doFilter(request, response);
  }

  private static String key(HttpServletRequest request) {
    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    if (authentication != null
        && authentication.isAuthenticated()
        && !(authentication instanceof AnonymousAuthenticationToken)) {
      return "user:" + authentication.getName();
    }
    return "ip:" + request.getRemoteAddr();
  }

  private static final class Window {
    private final long resetAt;
    private int count;

    private Window(long resetAt, int count) {
      this.resetAt = resetAt;
      this.count = count;
    }
  }
}
