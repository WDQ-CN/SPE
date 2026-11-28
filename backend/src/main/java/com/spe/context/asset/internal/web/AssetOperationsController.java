package com.spe.context.asset.internal.web;

import com.spe.common.page.PageResult;
import com.spe.common.security.AuthenticatedOperator;
import com.spe.common.web.Result;
import com.spe.context.asset.internal.AssetMaintenanceIssue;
import com.spe.context.asset.internal.AssetMaintenanceView;
import com.spe.context.asset.internal.AssetOperationsService;
import com.spe.context.asset.internal.AssetTransferView;
import com.spe.context.asset.internal.web.dto.AssetOperationsRequests;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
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

/** 资产维修与转移（docs/erp/38）。 */
@RestController
@RequestMapping("/api/assets")
@PreAuthorize("hasAnyRole('ADMIN','MANAGER')")
@Validated
@RequiredArgsConstructor
public class AssetOperationsController {

  private final AssetOperationsService operationsService;

  @GetMapping("/maintenance")
  public Result<PageResult<AssetMaintenanceView>> maintenance(
      @RequestParam(defaultValue = "1") @Min(1) int page,
      @RequestParam(defaultValue = "10") @Min(1) @Max(100) int size,
      @RequestParam(required = false) Long companyId,
      @RequestParam(required = false) Long assetId,
      @RequestParam(required = false) @Size(max = 16) String status,
      @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(
        operationsService.pageMaintenance(page, size, companyId, assetId, status, operator.uid()));
  }

  @PostMapping("/{assetId}/maintenance")
  public Result<AssetMaintenanceView> createMaintenance(
      @PathVariable long assetId,
      @Valid @RequestBody AssetOperationsRequests.CreateMaintenance request,
      @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(
        operationsService.createMaintenance(
            operator.uid(),
            assetId,
            request.maintenanceType(),
            request.description(),
            request.plannedDate()));
  }

  @PostMapping("/maintenance/{id}/start")
  public Result<AssetMaintenanceView> startMaintenance(
      @PathVariable long id, @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(operationsService.startMaintenance(id, operator.uid()));
  }

  @PostMapping("/maintenance/{id}/complete")
  public Result<AssetMaintenanceView> completeMaintenance(
      @PathVariable long id,
      @Valid @RequestBody AssetOperationsRequests.CompleteMaintenance request,
      @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(operationsService.completeMaintenance(id, request.cost(), operator.uid()));
  }

  @PostMapping("/maintenance/{id}/cancel")
  public Result<AssetMaintenanceView> cancelMaintenance(
      @PathVariable long id, @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(operationsService.cancelMaintenance(id, operator.uid()));
  }

  /** 维修领料（PAH-006）：经库存出库并累计备件成本。 */
  @PostMapping("/maintenance/{id}/issues")
  public Result<AssetMaintenanceView> issuePart(
      @PathVariable long id,
      @Valid @RequestBody AssetOperationsRequests.IssuePart request,
      @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(
        operationsService.issuePart(
            id,
            request.warehouseId(),
            request.locationId(),
            request.itemId(),
            request.lotNo(),
            request.qty(),
            operator.uid()));
  }

  @GetMapping("/maintenance/{id}/issues")
  public Result<List<AssetMaintenanceIssue>> maintenanceIssues(
      @PathVariable long id, @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(operationsService.maintenanceIssues(id, operator.uid()));
  }

  @GetMapping("/transfers")
  public Result<PageResult<AssetTransferView>> transfers(
      @RequestParam(defaultValue = "1") @Min(1) int page,
      @RequestParam(defaultValue = "10") @Min(1) @Max(100) int size,
      @RequestParam(required = false) Long companyId,
      @RequestParam(required = false) Long assetId,
      @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(operationsService.pageTransfers(page, size, companyId, assetId, operator.uid()));
  }

  @PostMapping("/{assetId}/transfer")
  public Result<AssetTransferView> transfer(
      @PathVariable long assetId,
      @Valid @RequestBody AssetOperationsRequests.Transfer request,
      @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(
        operationsService.transfer(
            operator.uid(), assetId, request.toPlantId(), request.transferDate(), request.reason()));
  }
}
