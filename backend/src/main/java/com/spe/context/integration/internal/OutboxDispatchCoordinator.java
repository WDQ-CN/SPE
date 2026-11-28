package com.spe.context.integration.internal;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/** outbox 幂等派发协调：同一时刻只允许一个实例派发，返回 -1 表示未抢到锁。 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OutboxDispatchCoordinator {

  /** 锁覆盖最坏批处理时间（50 个事件 × 多订阅 × 5 秒超时），避免批内被另一实例接管。 */
  private static final int LOCK_MINUTES = 10;

  private final OutboxDispatchLockMapper lockMapper;
  private final WebhookDispatcher dispatcher;
  private final String owner = "instance-" + UUID.randomUUID();

  public int dispatchOnce() {
    LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
    if (lockMapper.tryAcquire(owner, now, now.plusMinutes(LOCK_MINUTES)) == 0) {
      return -1;
    }
    try {
      return dispatcher.dispatch();
    } finally {
      lockMapper.release(owner);
    }
  }
}
