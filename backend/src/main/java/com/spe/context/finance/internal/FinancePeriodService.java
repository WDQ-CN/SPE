package com.spe.context.finance.internal;

import com.spe.common.web.BizException;
import com.spe.common.web.ErrorCode;
import com.spe.context.masterdata.api.CompanyBrief;
import com.spe.context.masterdata.api.MasterDataQueryFacade;
import com.spe.context.system.api.AuditAction;
import com.spe.context.system.api.AuditFacade;
import com.spe.context.system.api.AuditTargetType;
import com.spe.context.system.api.DataScopeFacade;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DeadlockLoserDataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 会计期间（docs/erp/34 §5.5、FIN-006）：关闭后禁止过账，重开需 ADMIN 并留原因。 */
@Service
@RequiredArgsConstructor
public class FinancePeriodService {

  private final FiscalPeriodMapper periodMapper;
  private final MasterDataQueryFacade masterDataQueryFacade;
  private final AuditFacade auditFacade;
  private final DataScopeFacade dataScopeFacade;

  /** 每次过账前校验：期间无记录视为 OPEN；用当前读与关账串行化，避免把凭证写进刚关闭的期间。 */
  @Transactional(readOnly = true)
  public void requireOpen(long companyId, LocalDate entryDate) {
    LocalDate date = entryDate == null ? LocalDate.now() : entryDate;
    periodMapper
        .lockByPeriod(companyId, date.getYear(), date.getMonthValue())
        .filter(period -> period.getStatus() != FiscalPeriodStatus.OPEN)
        .ifPresent(
            period -> {
              throw new BizException(
                  ErrorCode.FISCAL_PERIOD_CLOSED,
                  "会计期间 " + date.getYear() + "-" + date.getMonthValue() + " 已关闭");
            });
  }

  @Transactional(readOnly = true)
  public List<FiscalPeriodView> list(long companyId, int year, long operatorId) {
    ensureCompany(companyId, operatorId);
    validateCompany(companyId);
    validateYear(year);
    Map<Integer, FiscalPeriod> rows =
        periodMapper.listByYear(companyId, year).stream()
            .collect(Collectors.toMap(FiscalPeriod::getPeriod, Function.identity()));
    return IntStream.rangeClosed(1, 12)
        .mapToObj(
            month -> {
              FiscalPeriod period = rows.get(month);
              if (period == null) {
                return new FiscalPeriodView(
                    null, year, month, FiscalPeriodStatus.OPEN, null, null, null, null);
              }
              return new FiscalPeriodView(
                  period.getId(),
                  year,
                  month,
                  period.getStatus(),
                  period.getClosedBy(),
                  period.getClosedAt(),
                  period.getReopenedBy(),
                  period.getReopenedAt());
            })
        .toList();
  }

  @Transactional
  public FiscalPeriodView close(long operatorId, long companyId, int year, int month) {
    ensureCompany(companyId, operatorId);
    validateCompany(companyId);
    validateYearMonth(year, month);
    LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
    FiscalPeriod period = periodMapper.lockByPeriod(companyId, year, month).orElse(null);
    if (period == null) {
      FiscalPeriod created = new FiscalPeriod();
      created.setCompanyId(companyId);
      created.setFiscalYear(year);
      created.setPeriod(month);
      created.setStatus(FiscalPeriodStatus.CLOSED);
      created.setClosedBy(operatorId);
      created.setClosedAt(now);
      created.setVersion(0);
      try {
        periodMapper.insert(created);
      } catch (DuplicateKeyException
          | DeadlockLoserDataAccessException
          | CannotAcquireLockException ex) {
        // 首次关账并发：无记录时双方 FOR UPDATE 取到 gap 锁，插入意向锁互等可能以死锁收场；
        // 统一转 2407 让前端刷新后重试，而不是 500。
        throw new BizException(ErrorCode.FISCAL_PERIOD_STATUS_INVALID, "期间已被他人处理");
      }
      auditFacade.record(
          AuditAction.FINANCE_PERIOD_CLOSE,
          AuditTargetType.FISCAL_PERIOD,
          created.getId(),
          Map.of("year", year, "period", month));
      return viewOf(created);
    }
    if (period.getStatus() != FiscalPeriodStatus.OPEN) {
      throw new BizException(ErrorCode.FISCAL_PERIOD_STATUS_INVALID, "期间已关闭或锁定");
    }
    if (periodMapper.markClosed(period.getId(), operatorId, now) == 0) {
      throw new BizException(ErrorCode.FISCAL_PERIOD_STATUS_INVALID);
    }
    auditFacade.record(
        AuditAction.FINANCE_PERIOD_CLOSE,
        AuditTargetType.FISCAL_PERIOD,
        period.getId(),
        Map.of("year", year, "period", month));
    return list(companyId, year, operatorId).stream()
        .filter(view -> view.period() == month)
        .findFirst()
        .orElseThrow();
  }

  @Transactional
  public FiscalPeriodView reopen(
      long operatorId, long companyId, int year, int month, String reason) {
    ensureCompany(companyId, operatorId);
    validateCompany(companyId);
    validateYearMonth(year, month);
    if (reason == null || reason.isBlank()) {
      throw new BizException(ErrorCode.FISCAL_PERIOD_STATUS_INVALID, "重开必须填写原因");
    }
    FiscalPeriod period =
        periodMapper
            .lockByPeriod(companyId, year, month)
            .orElseThrow(
                () -> new BizException(ErrorCode.FISCAL_PERIOD_STATUS_INVALID, "期间未关闭"));
    if (period.getStatus() != FiscalPeriodStatus.CLOSED) {
      throw new BizException(ErrorCode.FISCAL_PERIOD_STATUS_INVALID, "仅已关闭期间可重开");
    }
    LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
    if (periodMapper.markReopened(period.getId(), operatorId, now) == 0) {
      throw new BizException(ErrorCode.FISCAL_PERIOD_STATUS_INVALID);
    }
    auditFacade.record(
        AuditAction.FINANCE_PERIOD_REOPEN,
        AuditTargetType.FISCAL_PERIOD,
        period.getId(),
        Map.of("year", year, "period", month, "reason", reason.trim()));
    return list(companyId, year, operatorId).stream()
        .filter(view -> view.period() == month)
        .findFirst()
        .orElseThrow();
  }

  private void ensureCompany(long companyId, long operatorId) {
    if (!dataScopeFacade.scopeOf(operatorId).allowsCompany(companyId)) {
      throw new BizException(ErrorCode.DATA_SCOPE_DENIED);
    }
  }

  private void validateCompany(long companyId) {
    masterDataQueryFacade
        .findCompany(companyId)
        .filter(CompanyBrief::active)
        .orElseThrow(() -> new BizException(ErrorCode.COMPANY_NOT_FOUND));
  }

  private static void validateYear(int year) {
    if (year < 2000 || year > 2100) {
      throw new BizException(ErrorCode.BAD_REQUEST, "会计年度必须在 2000~2100 之间");
    }
  }

  private static void validateYearMonth(int year, int month) {
    validateYear(year);
    if (month < 1 || month > 12) {
      throw new BizException(ErrorCode.BAD_REQUEST, "会计期间必须在 1~12 之间");
    }
  }

  private static FiscalPeriodView viewOf(FiscalPeriod period) {
    return new FiscalPeriodView(
        period.getId(),
        period.getFiscalYear(),
        period.getPeriod(),
        period.getStatus(),
        period.getClosedBy(),
        period.getClosedAt(),
        period.getReopenedBy(),
        period.getReopenedAt());
  }
}
