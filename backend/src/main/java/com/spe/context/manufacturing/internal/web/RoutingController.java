package com.spe.context.manufacturing.internal.web;

import com.spe.common.page.PageResult;
import com.spe.common.security.AuthenticatedOperator;
import com.spe.common.web.Result;
import com.spe.context.manufacturing.internal.RoutingHeader;
import com.spe.context.manufacturing.internal.RoutingService;
import com.spe.context.manufacturing.internal.RoutingView;
import com.spe.context.manufacturing.internal.web.dto.ManufacturingMasterRequests;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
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

/** 工艺路线（docs/erp/36、MFG-001/MFG-009）。 */
@RestController
@RequestMapping("/api/manufacturing/routings")
@PreAuthorize("hasAnyRole('ADMIN','MANAGER')")
@Validated
@RequiredArgsConstructor
public class RoutingController {

  private final RoutingService routingService;

  @GetMapping
  public Result<PageResult<RoutingHeader>> list(
      @RequestParam(defaultValue = "1") @Min(1) int page,
      @RequestParam(defaultValue = "10") @Min(1) @Max(100) int size,
      @RequestParam(required = false) Long companyId,
      @RequestParam(required = false) Long itemId,
      @RequestParam(required = false) @Size(max = 16) String status,
      @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(routingService.page(page, size, companyId, itemId, status, operator.uid()));
  }

  @PostMapping
  public Result<RoutingView> create(
      @Valid @RequestBody ManufacturingMasterRequests.CreateRouting request,
      @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(
        routingService.create(
            operator.uid(),
            request.companyId(),
            request.itemId(),
            request.version(),
            request.operations().stream()
                .map(
                    operation ->
                        new RoutingService.OperationCommand(
                            operation.opNo(),
                            operation.name(),
                            operation.workCenterId(),
                            operation.setupMinutes(),
                            operation.runMinutesPerUnit()))
                .toList()));
  }

  @GetMapping("/{id}")
  public Result<RoutingView> detail(
      @PathVariable long id, @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(routingService.detail(id, operator.uid()));
  }

  @PostMapping("/{id}/activate")
  public Result<RoutingView> activate(
      @PathVariable long id, @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(routingService.activate(id, operator.uid()));
  }
}
