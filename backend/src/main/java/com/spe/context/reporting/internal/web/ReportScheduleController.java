package com.spe.context.reporting.internal.web;

import com.spe.common.security.AuthenticatedOperator;
import com.spe.common.web.Result;
import com.spe.context.reporting.internal.ReportScheduleService;
import com.spe.context.reporting.internal.ReportScheduleView;
import com.spe.context.reporting.internal.web.dto.ReportScheduleRequest;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 报表周期调度（docs/erp/39）。 */
@RestController
@RequestMapping("/api/reports/schedules")
@PreAuthorize("hasAnyRole('ADMIN','MANAGER')")
@Validated
@RequiredArgsConstructor
public class ReportScheduleController {

  private final ReportScheduleService scheduleService;

  @GetMapping
  public Result<List<ReportScheduleView>> list(
      @RequestParam(required = false) Long companyId,
      @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(scheduleService.list(companyId, operator.uid()));
  }

  @PostMapping
  public Result<ReportScheduleView> create(
      @Valid @RequestBody ReportScheduleRequest request,
      @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(
        scheduleService.create(
            operator.uid(),
            request.companyId(),
            request.code(),
            request.cronExpression(),
            request.offsetDays()));
  }

  @PostMapping("/{id}/enable")
  public Result<ReportScheduleView> enable(
      @PathVariable long id, @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(scheduleService.setEnabled(id, true, operator.uid()));
  }

  @PostMapping("/{id}/disable")
  public Result<ReportScheduleView> disable(
      @PathVariable long id, @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(scheduleService.setEnabled(id, false, operator.uid()));
  }

  @DeleteMapping("/{id}")
  public Result<Void> delete(
      @PathVariable long id, @AuthenticationPrincipal AuthenticatedOperator operator) {
    scheduleService.delete(id, operator.uid());
    return Result.ok();
  }
}
