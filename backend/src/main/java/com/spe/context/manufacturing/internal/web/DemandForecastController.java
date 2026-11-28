package com.spe.context.manufacturing.internal.web;

import com.spe.common.security.AuthenticatedOperator;
import com.spe.common.web.Result;
import com.spe.context.manufacturing.internal.DemandForecastService;
import com.spe.context.manufacturing.internal.DemandForecastView;
import com.spe.context.manufacturing.internal.ForecastAccuracyView;
import com.spe.context.manufacturing.internal.SopSummaryView;
import com.spe.context.manufacturing.internal.web.dto.UpsertDemandForecastRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 需求预测与 S&OP（docs/erp/36、MFG-010）。 */
@RestController
@RequestMapping("/api/manufacturing")
@PreAuthorize("hasAnyRole('ADMIN','MANAGER')")
@Validated
@RequiredArgsConstructor
public class DemandForecastController {

  private final DemandForecastService forecastService;

  @GetMapping("/forecasts")
  public Result<List<DemandForecastView>> list(
      @RequestParam long companyId,
      @RequestParam @Pattern(regexp = "\\d{4}-(0[1-9]|1[0-2])") String period,
      @RequestParam(required = false) Long itemId,
      @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(forecastService.list(companyId, period, itemId, operator.uid()));
  }

  @PutMapping("/forecasts")
  public Result<DemandForecastView> upsert(
      @Valid @RequestBody UpsertDemandForecastRequest request,
      @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(
        forecastService.upsert(
            operator.uid(),
            request.companyId(),
            request.itemId(),
            request.period(),
            request.qty()));
  }

  @GetMapping("/sop")
  public Result<SopSummaryView> summary(
      @RequestParam long companyId,
      @RequestParam @Pattern(regexp = "\\d{4}-(0[1-9]|1[0-2])") String period,
      @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(forecastService.summary(companyId, period, operator.uid()));
  }

  /** 预测准确率回算（MFG-010）：预测 vs 实际发货，按月对齐。 */
  @GetMapping("/forecast-accuracy")
  public Result<ForecastAccuracyView> accuracy(
      @RequestParam long companyId,
      @RequestParam @Pattern(regexp = "\\d{4}-(0[1-9]|1[0-2])") String fromPeriod,
      @RequestParam @Pattern(regexp = "\\d{4}-(0[1-9]|1[0-2])") String toPeriod,
      @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(forecastService.accuracy(companyId, fromPeriod, toPeriod, operator.uid()));
  }
}
