package com.spe.context.manufacturing.internal.web;

import com.spe.common.page.PageResult;
import com.spe.common.web.Result;
import com.spe.context.manufacturing.internal.WorkCenter;
import com.spe.context.manufacturing.internal.WorkCenterLoadView;
import com.spe.context.manufacturing.internal.WorkCenterService;
import com.spe.context.manufacturing.internal.web.dto.ManufacturingMasterRequests;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 工作中心（docs/erp/36、MFG-009）。 */
@RestController
@RequestMapping("/api/manufacturing/work-centers")
@PreAuthorize("hasAnyRole('ADMIN','MANAGER')")
@Validated
@RequiredArgsConstructor
public class WorkCenterController {

  private final WorkCenterService workCenterService;

  @GetMapping
  public Result<PageResult<WorkCenter>> list(
      @RequestParam(defaultValue = "1") @Min(1) int page,
      @RequestParam(defaultValue = "10") @Min(1) @Max(100) int size,
      @RequestParam(required = false) Long companyId,
      @RequestParam(required = false) Long plantId,
      @RequestParam(required = false) @Size(max = 16) String status,
      @org.springframework.security.core.annotation.AuthenticationPrincipal
          com.spe.common.security.AuthenticatedOperator operator) {
    return Result.ok(
        workCenterService.page(page, size, companyId, plantId, status, operator.uid()));
  }

  @GetMapping("/load")
  public Result<java.util.List<WorkCenterLoadView>> load(
      @RequestParam long companyId,
      @RequestParam long plantId,
      @org.springframework.security.core.annotation.AuthenticationPrincipal
          com.spe.common.security.AuthenticatedOperator operator) {
    return Result.ok(workCenterService.load(companyId, plantId, operator.uid()));
  }

  @PostMapping
  public Result<WorkCenter> create(
      @Valid @RequestBody ManufacturingMasterRequests.CreateWorkCenter request,
      @org.springframework.security.core.annotation.AuthenticationPrincipal
          com.spe.common.security.AuthenticatedOperator operator) {
    return Result.ok(
        workCenterService.create(
            operator.uid(),
            request.companyId(),
            request.plantId(),
            request.code(),
            request.name(),
            request.capacityPerDay(),
            request.hourlyRate()));
  }

  @PutMapping("/{id}")
  public Result<WorkCenter> update(
      @PathVariable long id,
      @Valid @RequestBody ManufacturingMasterRequests.UpdateWorkCenter request,
      @org.springframework.security.core.annotation.AuthenticationPrincipal
          com.spe.common.security.AuthenticatedOperator operator) {
    return Result.ok(
        workCenterService.update(
            id,
            request.code(),
            request.name(),
            request.capacityPerDay(),
            request.hourlyRate(),
            request.version(),
            operator.uid()));
  }

  @PutMapping("/{id}/status")
  public Result<WorkCenter> changeStatus(
      @PathVariable long id,
      @Valid @RequestBody ManufacturingMasterRequests.ChangeWorkCenterStatus request,
      @org.springframework.security.core.annotation.AuthenticationPrincipal
          com.spe.common.security.AuthenticatedOperator operator) {
    return Result.ok(
        workCenterService.changeStatus(
            id, request.status(), request.version(), operator.uid()));
  }
}
