package com.spe.context.reporting.internal;

import com.spe.common.web.BizException;
import com.spe.common.web.ErrorCode;
import com.spe.context.system.api.AuditAction;
import com.spe.context.system.api.AuditFacade;
import com.spe.context.system.api.AuditTargetType;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/** 单次异步报表执行：先抢占 PENDING，再写快照；失败落 FAILED 并可重试。 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ReportRunExecutor {

  private static final int SNAPSHOT_TTL_DAYS = 7;

  private final ReportRunMapper runMapper;
  private final ReportDefinitionMapper definitionMapper;
  private final ReportQueryRunner queryRunner;
  private final ObjectMapper objectMapper;
  private final AuditFacade auditFacade;

  @Transactional
  public void execute(long runId) {
    ReportRun run =
        runMapper
            .findById(runId)
            .orElseThrow(() -> new BizException(ErrorCode.REPORT_RUN_NOT_FOUND));
    if (!"PENDING".equals(run.getStatus())) {
      return;
    }
    LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
    if (runMapper.markRunning(runId, now) == 0) {
      return;
    }
    long started = System.nanoTime();
    ReportDefinition definition =
        definitionMapper
            .findById(run.getDefinitionId())
            .orElseThrow(() -> new BizException(ErrorCode.REPORT_DEFINITION_NOT_FOUND));
    try {
      List<Map<String, Object>> rows = queryRunner.query(definition, run.getCompanyId(), run.getAsOf());
      long duration = (System.nanoTime() - started) / 1_000_000;
      String json = objectMapper.writeValueAsString(rows);
      if (runMapper.markSuccess(
              runId, rows.size(), json, duration, now.plusDays(SNAPSHOT_TTL_DAYS))
          == 0) {
        return;
      }
      auditFacade.record(
          AuditAction.REPORT_RUN,
          AuditTargetType.REPORT_RUN,
          runId,
          Map.of(
              "code", definition.getCode(),
              "companyId", run.getCompanyId(),
              "rows", rows.size(),
              "async", true));
    } catch (RuntimeException ex) {
      long duration = (System.nanoTime() - started) / 1_000_000;
      runMapper.markFailed(runId, truncate(ex.getMessage()), duration);
      log.warn("异步报表运行失败：run={} code={}", runId, definition.getCode(), ex);
    }
  }

  private static String truncate(String value) {
    if (value == null) {
      return "报表执行失败";
    }
    return value.length() <= 500 ? value : value.substring(0, 500);
  }
}
