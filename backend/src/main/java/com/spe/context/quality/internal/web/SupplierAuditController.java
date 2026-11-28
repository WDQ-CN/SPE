package com.spe.context.quality.internal.web;

import com.spe.common.page.PageResult;
import com.spe.common.security.AuthenticatedOperator;
import com.spe.common.web.Result;
import com.spe.context.quality.internal.SupplierAuditService;
import com.spe.context.quality.internal.SupplierAuditSummaryView;
import com.spe.context.quality.internal.SupplierAuditView;
import com.spe.context.quality.internal.web.dto.SupplierAuditRequests;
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

/** 供应商审核（docs/erp/37、QMS-009）。 */
@RestController
@RequestMapping("/api/quality/audits")
@PreAuthorize("hasAnyRole('ADMIN','MANAGER')")
@Validated
@RequiredArgsConstructor
public class SupplierAuditController {

  private final SupplierAuditService auditService;

  @GetMapping
  public Result<PageResult<SupplierAuditSummaryView>> list(
      @RequestParam(defaultValue = "1") @Min(1) int page,
      @RequestParam(defaultValue = "10") @Min(1) @Max(100) int size,
      @RequestParam(required = false) Long companyId,
      @RequestParam(required = false) Long supplierId,
      @RequestParam(required = false) @Size(max = 16) String status,
      @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(auditService.page(page, size, companyId, supplierId, status, operator.uid()));
  }

  @PostMapping
  public Result<SupplierAuditView> create(
      @Valid @RequestBody SupplierAuditRequests.Create request,
      @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(
        auditService.create(
            operator.uid(),
            request.companyId(),
            request.supplierId(),
            request.auditType(),
            request.plannedDate(),
            request.leadAuditor(),
            request.scope()));
  }

  @GetMapping("/{id}")
  public Result<SupplierAuditView> detail(
      @PathVariable long id, @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(auditService.detail(id, operator.uid()));
  }

  @PostMapping("/{id}/start")
  public Result<SupplierAuditView> start(
      @PathVariable long id, @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(auditService.start(id, operator.uid()));
  }

  @PostMapping("/{id}/findings")
  public Result<SupplierAuditView> addFinding(
      @PathVariable long id,
      @Valid @RequestBody SupplierAuditRequests.AddFinding request,
      @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(
        auditService.addFinding(
            operator.uid(),
            id,
            request.severity(),
            request.description(),
            request.correctiveAction(),
            request.dueDate()));
  }

  @PostMapping("/{id}/findings/{findingId}/close")
  public Result<SupplierAuditView> closeFinding(
      @PathVariable long id,
      @PathVariable long findingId,
      @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(auditService.closeFinding(id, findingId, operator.uid()));
  }

  @PostMapping("/{id}/complete")
  public Result<SupplierAuditView> complete(
      @PathVariable long id,
      @Valid @RequestBody SupplierAuditRequests.Complete request,
      @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(auditService.complete(id, request.summary(), operator.uid()));
  }

  @PostMapping("/{id}/cancel")
  public Result<SupplierAuditView> cancel(
      @PathVariable long id, @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(auditService.cancel(id, operator.uid()));
  }
}
