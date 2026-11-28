package com.spe.context.system.internal.security;

import java.time.Duration;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** API 限流配置（docs/erp/40 INT-005）；单机固定窗口，多实例部署需改为网关/Redis。 */
@Data
@ConfigurationProperties("app.api.rate-limit")
public class ApiRateLimitProperties {

  /** 默认开启；测试基类显式关闭，避免用例累计请求触发 429。 */
  private boolean enabled = true;

  private int maxPerMinute = 1200;

  private int maxEntries = 10_000;

  /** 固定窗口长度，默认 1 分钟。 */
  private Duration window = Duration.ofMinutes(1);
}
