package com.spe.context.reporting.internal;

import com.spe.common.web.BizException;
import com.spe.common.web.ErrorCode;
import com.spe.context.masterdata.api.CompanyBrief;
import com.spe.context.masterdata.api.MasterDataQueryFacade;
import com.spe.context.system.api.AuditAction;
import com.spe.context.system.api.AuditFacade;
import com.spe.context.system.api.AuditTargetType;
import com.spe.context.system.api.DataScope;
import com.spe.context.system.api.DataScopeFacade;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 报表周期调度订阅（docs/erp/39）。 */
@Service
@RequiredArgsConstructor
public class ReportScheduleService {

  private static final int MAX_OFFSET_DAYS = 30;

  private final ReportScheduleMapper scheduleMapper;
  private final ReportDefinitionMapper definitionMapper;
  private final MasterDataQueryFacade masterDataQueryFacade;
  private final AuditFacade auditFacade;
  private final DataScopeFacade dataScopeFacade;

  @Transactional
  public ReportScheduleView create(
      long operatorId, long companyId, String code, String cronExpression, Integer offsetDays) {
    ensureCompany(companyId, operatorId);
    masterDataQueryFacade
        .findCompany(companyId)
        .filter(CompanyBrief::active)
        .orElseThrow(() -> new BizException(ErrorCode.COMPANY_NOT_FOUND));
    ReportDefinition definition =
        definitionMapper
            .findByCode(code)
            .filter(found -> "ACTIVE".equals(found.getStatus()))
            .orElseThrow(() -> new BizException(ErrorCode.REPORT_DEFINITION_NOT_FOUND));
    String cron = normalizeCron(cronExpression);
    int offset = offsetDays == null ? 0 : offsetDays;
    if (offset < 0 || offset > MAX_OFFSET_DAYS) {
      throw new BizException(ErrorCode.REPORT_SCHEDULE_INVALID, "截止日偏移必须在 0~30 天");
    }
    LocalDateTime next = nextRun(cron, LocalDateTime.now(ZoneOffset.UTC));
    ReportSchedule schedule = new ReportSchedule();
    schedule.setCompanyId(companyId);
    schedule.setDefinitionId(definition.getId());
    schedule.setCronExpression(cron);
    schedule.setAsOfOffsetDays(offset);
    schedule.setEnabled(true);
    schedule.setNextRunAt(next);
    schedule.setCreatedBy(operatorId);
    schedule.setVersion(0);
    scheduleMapper.insert(schedule);
    auditFacade.record(
        AuditAction.REPORT_SCHEDULE_CREATE,
        AuditTargetType.REPORT_SCHEDULE,
        schedule.getId(),
        Map.of(
            "companyId", companyId,
            "code", definition.getCode(),
            "cron", cron,
            "offsetDays", offset));
    return view(schedule.getId());
  }

  @Transactional(readOnly = true)
  public List<ReportScheduleView> list(Long companyId, long operatorId) {
    DataScope scope = dataScopeFacade.scopeOf(operatorId);
    if (!scope.isAll() && companyId != null && !scope.allowsCompany(companyId)) {
      throw new BizException(ErrorCode.DATA_SCOPE_DENIED);
    }
    return scheduleMapper.findAll(scope.enforceCompany(companyId));
  }

  @Transactional
  public ReportScheduleView setEnabled(long id, boolean enabled, long operatorId) {
    ReportSchedule schedule =
        scheduleMapper
            .findById(id)
            .orElseThrow(() -> new BizException(ErrorCode.REPORT_SCHEDULE_NOT_FOUND));
    ensureCompany(schedule.getCompanyId(), operatorId);
    scheduleMapper.setEnabled(id, enabled);
    auditFacade.record(
        enabled ? AuditAction.REPORT_SCHEDULE_ENABLE : AuditAction.REPORT_SCHEDULE_DISABLE,
        AuditTargetType.REPORT_SCHEDULE,
        id,
        Map.of("companyId", schedule.getCompanyId(), "operatorId", operatorId));
    return view(id);
  }

  @Transactional
  public void delete(long id, long operatorId) {
    ReportSchedule schedule =
        scheduleMapper
            .findById(id)
            .orElseThrow(() -> new BizException(ErrorCode.REPORT_SCHEDULE_NOT_FOUND));
    ensureCompany(schedule.getCompanyId(), operatorId);
    scheduleMapper.deleteById(id);
    auditFacade.record(
        AuditAction.REPORT_SCHEDULE_DELETE,
        AuditTargetType.REPORT_SCHEDULE,
        id,
        Map.of("companyId", schedule.getCompanyId(), "operatorId", operatorId));
  }

  static LocalDateTime nextRun(String cron, LocalDateTime from) {
    CronExpression expression = CronExpression.parse(cron);
    LocalDateTime next = expression.next(from);
    if (next == null) {
      throw new BizException(ErrorCode.REPORT_SCHEDULE_INVALID, "cron 没有可执行的下一次时间");
    }
    return next;
  }

  private static String normalizeCron(String cronExpression) {
    if (cronExpression == null || cronExpression.isBlank()) {
      throw new BizException(ErrorCode.REPORT_SCHEDULE_INVALID, "cron 不能为空");
    }
    String cron = cronExpression.trim().toUpperCase(Locale.ROOT);
    try {
      CronExpression.parse(cron);
    } catch (RuntimeException ex) {
      throw new BizException(ErrorCode.REPORT_SCHEDULE_INVALID, "cron 表达式不合法");
    }
    return cron;
  }

  private void ensureCompany(long companyId, long operatorId) {
    if (!dataScopeFacade.scopeOf(operatorId).allowsCompany(companyId)) {
      throw new BizException(ErrorCode.DATA_SCOPE_DENIED);
    }
  }

  private ReportScheduleView view(long id) {
    return scheduleMapper
        .findViewById(id)
        .orElseThrow(() -> new BizException(ErrorCode.REPORT_SCHEDULE_NOT_FOUND));
  }
}
