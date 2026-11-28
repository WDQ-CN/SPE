package com.spe.context.integration.internal;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** 启用 Spring 调度；outbox 定时任务本身由 `outbox-dispatch-enabled` 控制。 */
@Configuration
@EnableScheduling
public class IntegrationSchedulingConfig {}
