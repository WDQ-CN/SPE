package com.spe.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.spe.context.integration.internal.OutboxDispatchCoordinator;
import com.spe.context.integration.internal.OutboxDispatchLockMapper;
import com.spe.context.integration.internal.OutboxEventMapper;
import com.spe.context.integration.internal.OutboxService;
import com.spe.context.integration.internal.OutboxStatus;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

/** E6 集成：outbox 定时派发锁与死信重放（docs/erp/40，INT-003/INT-004）。 */
@Transactional
class OutboxDispatchApiIntegrationTest extends AbstractIntegrationTest {

  @Autowired private OutboxService outboxService;
  @Autowired private OutboxDispatchCoordinator coordinator;
  @Autowired private OutboxDispatchLockMapper lockMapper;
  @Autowired private OutboxEventMapper outboxMapper;

  @Test
  @DisplayName("派发协调器抢锁、无订阅事件直接 SENT、锁释放后可再次派发")
  void coordinatorDispatchAndLock() throws Exception {
    long eventId = outboxService.append("TEST_EVENT", 1L, Map.of("k", "v"));
    assertThat(coordinator.dispatchOnce()).isGreaterThanOrEqualTo(1);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT status FROM outbox_event WHERE id = ?", String.class, eventId))
        .isEqualTo("SENT");
    LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
    assertThat(lockMapper.tryAcquire("probe", now, now.plusMinutes(1))).isEqualTo(1);
    assertThat(lockMapper.release("probe")).isEqualTo(1);
  }

  @Test
  @DisplayName("锁被其他实例持有时跳过派发；死信可人工重放且状态守卫生效")
  void lockContentionAndReplay() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    long blockedId = outboxService.append("BLOCKED_EVENT", 2L, Map.of("k", "v"));
    LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
    assertThat(lockMapper.tryAcquire("other-instance", now, now.plusMinutes(5))).isEqualTo(1);
    assertThat(coordinator.dispatchOnce()).isEqualTo(-1);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT status FROM outbox_event WHERE id = ?", String.class, blockedId))
        .isEqualTo("PENDING");
    lockMapper.release("other-instance");

    long replayId = outboxService.append("REPLAY_EVENT", 3L, Map.of("k", "v"));
    jdbcTemplate.update(
        "UPDATE outbox_event SET status = 'DEAD', attempts = 5, last_error = 'boom' WHERE id = ?",
        replayId);
    JsonNode replayed =
        performOk(
            authed(
                post("/api/integrations/outbox/" + replayId + "/replay"), admin));
    assertThat(replayed.path("status").asText()).isEqualTo("PENDING");
    assertThat(replayed.path("attempts").asInt()).isZero();
    mockMvc
        .perform(authed(post("/api/integrations/outbox/" + replayId + "/replay"), admin))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2274));
    Long replayAudits =
        jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM audit_log WHERE action = 'OUTBOX_REPLAY' AND target_id = ?",
            Long.class,
            replayId);
    assertThat(replayAudits).isEqualTo(1L);
  }

  @Test
  @DisplayName("重放后在途派发的旧尝试号不能覆盖 PENDING 状态")
  void replayWinsOverInFlightDispatch() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    long eventId = outboxService.append("RACE_EVENT", 9L, Map.of("k", "v"));
    jdbcTemplate.update(
        "UPDATE outbox_event SET status = 'FAILED', attempts = 5, last_error = 'boom' WHERE id = ?",
        eventId);
    outboxService.replay(eventId, userIdOf(ADMIN_USERNAME));
    int lateWrite =
        outboxMapper.markFailure(
            eventId,
            OutboxStatus.FAILED,
            6,
            "late failure",
            LocalDateTime.now(ZoneOffset.UTC).plusMinutes(1),
            5,
            "test-owner");
    assertThat(lateWrite).isZero();
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT status FROM outbox_event WHERE id = ?", String.class, eventId))
        .isEqualTo("PENDING");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT attempts FROM outbox_event WHERE id = ?", Integer.class, eventId))
        .isZero();
    assertThat(admin).isNotBlank();
  }

  @Test
  @DisplayName("outbox 领取租约互斥：未过期不可被其他实例接管，过期后可接管")
  void claimLeaseIsExclusive() throws Exception {
    long eventId = outboxService.append("LEASE_EVENT", 11L, Map.of("k", "v"));
    LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
    assertThat(outboxMapper.claim(eventId, 0, "owner-a", now, now.minusMinutes(5))).isEqualTo(1);
    assertThat(outboxMapper.claim(eventId, 0, "owner-b", now, now.minusMinutes(5))).isZero();
    assertThat(
            outboxMapper.claim(
                eventId, 0, "owner-b", now, now.plusMinutes(6)))
        .isEqualTo(1);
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
