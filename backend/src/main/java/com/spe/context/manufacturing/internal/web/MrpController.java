package com.spe.context.manufacturing.internal.web;

import com.spe.common.page.PageResult;
import com.spe.common.security.AuthenticatedOperator;
import com.spe.common.web.Result;
import com.spe.context.manufacturing.internal.MrpRun;
import com.spe.context.manufacturing.internal.MrpRunView;
import com.spe.context.manufacturing.internal.MrpService;
import com.spe.context.manufacturing.internal.PlannedOrderView;
import com.spe.context.manufacturing.internal.web.dto.CreateMrpRunRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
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

/** MRP 计划运行（docs/erp/36、MFG-002）。 */
@RestController
@RequestMapping("/api/manufacturing/mrp")
@PreAuthorize("hasAnyRole('ADMIN','MANAGER')")
@Validated
@RequiredArgsConstructor
public class MrpController {

  private final MrpService mrpService;

  @GetMapping("/runs")
  public Result<PageResult<MrpRun>> runs(
      @RequestParam(defaultValue = "1") @Min(1) int page,
      @RequestParam(defaultValue = "10") @Min(1) @Max(100) int size,
      @RequestParam(required = false) Long companyId,
      @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(mrpService.page(page, size, companyId, operator.uid()));
  }

  @PostMapping("/runs")
  public Result<MrpRunView> run(
      @Valid @RequestBody CreateMrpRunRequest request,
      @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(mrpService.run(operator.uid(), request.companyId(), request.plantId()));
  }

  @GetMapping("/runs/{id}")
  public Result<MrpRunView> detail(
      @PathVariable long id, @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(mrpService.detail(id, operator.uid()));
  }

  @PostMapping("/planned-orders/{id}/convert")
  public Result<PlannedOrderView> convert(
      @PathVariable long id, @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(mrpService.convertToWorkOrder(operator.uid(), id));
  }

  @PostMapping("/planned-orders/{id}/cancel")
  public Result<PlannedOrderView> cancel(
      @PathVariable long id, @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(mrpService.cancel(id, operator.uid()));
  }
}
