package com.spe.context.reporting.internal;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** 报表周期调度 worker：锁定到期订阅，入队异步运行并推进 next_run_at。 */
@Slf4j
@Component
@ConditionalOnProperty(
    prefix = "app.reporting",
    name = "schedule-enabled",
    havingValue = "true",
    matchIfMissing = true)
@RequiredArgsConstructor
public class ReportScheduleWorker {

  private final ReportScheduleMapper scheduleMapper;
  private final ReportDefinitionMapper definitionMapper;
  private final ReportService reportService;

  @Scheduled(
      fixedDelayString = "${app.reporting.schedule-interval-ms:60000}",
      initialDelayString = "${app.reporting.schedule-initial-delay-ms:30000}")
  @Transactional
  public void processDue() {
    LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
    for (ReportSchedule schedule : scheduleMapper.findDueForUpdate(now, 20)) {
      try {
        process(schedule, now);
      } catch (RuntimeException ex) {
        log.error("报表周期调度入队失败：schedule={}", schedule.getId(), ex);
      }
    }
  }

  private void process(ReportSchedule schedule, LocalDateTime now) {
    ReportDefinition definition =
        definitionMapper.findById(schedule.getDefinitionId()).orElse(null);
    if (definition == null || !"ACTIVE".equals(definition.getStatus())) {
      scheduleMapper.setEnabled(schedule.getId(), false);
      log.warn("报表定义不可用，停用周期调度：schedule={}", schedule.getId());
      return;
    }
    LocalDateTime next = ReportScheduleService.nextRun(schedule.getCronExpression(), now);
    LocalDate asOf =
        LocalDate.now(ZoneOffset.UTC).minusDays(schedule.getAsOfOffsetDays() == null ? 0 : schedule.getAsOfOffsetDays());
    reportService.requestAsyncInternal(
        definition.getCode(), schedule.getCompanyId(), asOf, schedule.getCreatedBy());
    if (scheduleMapper.advance(schedule.getId(), schedule.getNextRunAt(), next, now) == 0) {
      throw new IllegalStateException("周期调度已被并发推进：" + schedule.getId());
    }
  }
}
