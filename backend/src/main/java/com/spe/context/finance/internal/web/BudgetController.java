package com.spe.context.finance.internal.web;

import com.spe.common.page.PageResult;
import com.spe.common.security.AuthenticatedOperator;
import com.spe.common.web.Result;
import com.spe.context.finance.internal.BudgetService;
import com.spe.context.finance.internal.BudgetView;
import com.spe.context.finance.internal.web.dto.FinanceRequests;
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
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 预算维护与查询（V1063；docs/erp/32 P2P-014、34 FIN-013）。 */
@RestController
@RequestMapping("/api/finance/budgets")
@PreAuthorize("hasAnyRole('ADMIN','MANAGER')")
@Validated
@RequiredArgsConstructor
public class BudgetController {

  private final BudgetService budgetService;

  @GetMapping
  public Result<PageResult<BudgetView>> list(
      @RequestParam(defaultValue = "1") @Min(1) int page,
      @RequestParam(defaultValue = "10") @Min(1) @Max(100) int size,
      @RequestParam(required = false) Long companyId,
      @RequestParam(required = false) Long plantId,
      @RequestParam(required = false) Integer year,
      @RequestParam(required = false) Integer month,
      @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(
        budgetService.page(page, size, companyId, plantId, year, month, operator.uid()));
  }

  @PostMapping
  public Result<BudgetView> create(
      @Valid @RequestBody FinanceRequests.CreateBudget request,
      @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(
        budgetService.create(
            operator.uid(),
            request.companyId(),
            request.plantId(),
            request.fiscalYear(),
            request.fiscalMonth(),
            request.amount()));
  }

  @PutMapping("/{id}")
  public Result<BudgetView> update(
      @PathVariable long id,
      @Valid @RequestBody FinanceRequests.UpdateBudget request,
      @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(budgetService.update(operator.uid(), id, request.amount(), request.version()));
  }

  @PostMapping("/{id}/close")
  public Result<BudgetView> close(
      @PathVariable long id,
      @Valid @RequestBody FinanceRequests.CloseBudget request,
      @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(budgetService.close(operator.uid(), id, request.version()));
  }
}
