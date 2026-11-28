package com.spe.context.quality.internal.web;

import com.spe.common.page.PageResult;
import com.spe.common.security.AuthenticatedOperator;
import com.spe.common.web.Result;
import com.spe.context.quality.internal.QualityCostService;
import com.spe.context.quality.internal.QualityCostView;
import com.spe.context.quality.internal.web.dto.QualityCostRequests;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 质量成本（docs/erp/37、QMS-011）。 */
@RestController
@RequestMapping("/api/quality/costs")
@PreAuthorize("hasAnyRole('ADMIN','MANAGER')")
@Validated
@RequiredArgsConstructor
public class QualityCostController {

  private final QualityCostService costService;

  @GetMapping
  public Result<PageResult<QualityCostView>> list(
      @RequestParam(defaultValue = "1") @Min(1) int page,
      @RequestParam(defaultValue = "10") @Min(1) @Max(100) int size,
      @RequestParam(required = false) Long companyId,
      @RequestParam(required = false) @Size(max = 24) String costType,
      @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(costService.page(page, size, companyId, costType, operator.uid()));
  }

  @PostMapping
  public Result<QualityCostView> create(
      @Valid @RequestBody QualityCostRequests.Create request,
      @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(
        costService.create(
            operator.uid(),
            request.companyId(),
            request.costType(),
            request.amount(),
            request.currency(),
            request.costDate(),
            request.supplierId(),
            request.itemId(),
            request.lotNo(),
            request.sourceType(),
            request.sourceId(),
            request.description()));
  }
}
