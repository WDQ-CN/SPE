package com.spe.context.finance.internal.web;

import com.spe.common.security.AuthenticatedOperator;
import com.spe.common.web.Result;
import com.spe.context.finance.internal.FinancePeriodService;
import com.spe.context.finance.internal.FiscalPeriodView;
import com.spe.context.finance.internal.web.dto.FinanceRequests;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 会计期间（docs/erp/34 §5.5、FIN-006）。 */
@RestController
@RequestMapping("/api/finance/periods")
@PreAuthorize("hasAnyRole('ADMIN','MANAGER')")
@Validated
@RequiredArgsConstructor
public class FinancePeriodController {

  private final FinancePeriodService periodService;

  @GetMapping
  public Result<List<FiscalPeriodView>> list(
      @RequestParam long companyId,
      @RequestParam @Min(2000) @Max(2100) int year,
      @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(periodService.list(companyId, year, operator.uid()));
  }

  @PostMapping("/{year}/{month}/close")
  public Result<FiscalPeriodView> close(
      @PathVariable @Min(2000) @Max(2100) int year,
      @PathVariable @Min(1) @Max(12) int month,
      @RequestParam long companyId,
      @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(periodService.close(operator.uid(), companyId, year, month));
  }

  @PostMapping("/{year}/{month}/reopen")
  @PreAuthorize("hasRole('ADMIN')")
  public Result<FiscalPeriodView> reopen(
      @PathVariable @Min(2000) @Max(2100) int year,
      @PathVariable @Min(1) @Max(12) int month,
      @RequestParam long companyId,
      @Valid @RequestBody FinanceRequests.ReopenPeriod request,
      @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(
        periodService.reopen(operator.uid(), companyId, year, month, request.reason()));
  }
}
