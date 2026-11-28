package com.spe.context.finance.internal.web;

import com.spe.common.page.PageResult;
import com.spe.common.security.AuthenticatedOperator;
import com.spe.common.web.Result;
import com.spe.context.finance.internal.ExpenseClaimService;
import com.spe.context.finance.internal.ExpenseClaimView;
import com.spe.context.finance.internal.web.dto.FinanceRequests;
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

/** 费用报销（V1065；docs/erp/34 FIN-013）。 */
@RestController
@RequestMapping("/api/finance/expenses")
@PreAuthorize("hasAnyRole('ADMIN','MANAGER')")
@Validated
@RequiredArgsConstructor
public class ExpenseClaimController {

  private final ExpenseClaimService expenseClaimService;

  @GetMapping
  public Result<PageResult<ExpenseClaimView>> list(
      @RequestParam(defaultValue = "1") @Min(1) int page,
      @RequestParam(defaultValue = "10") @Min(1) @Max(100) int size,
      @RequestParam(required = false) Long companyId,
      @RequestParam(required = false) @Size(max = 16) String status,
      @RequestParam(required = false) @Size(max = 64) String keyword,
      @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(
        expenseClaimService.page(page, size, companyId, status, keyword, operator.uid()));
  }

  @GetMapping("/{id}")
  public Result<ExpenseClaimView> detail(
      @PathVariable long id, @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(expenseClaimService.detail(id, operator.uid()));
  }

  @PostMapping
  public Result<ExpenseClaimView> create(
      @Valid @RequestBody FinanceRequests.CreateExpenseClaim request,
      @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(
        expenseClaimService.create(
            operator.uid(),
            request.companyId(),
            request.plantId(),
            request.category(),
            request.amount(),
            request.currency(),
            request.expenseDate(),
            request.description()));
  }

  @PostMapping("/{id}/submit")
  public Result<ExpenseClaimView> submit(
      @PathVariable long id,
      @Valid @RequestBody FinanceRequests.VersionedExpenseClaim request,
      @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(expenseClaimService.submit(id, operator.uid(), request.version()));
  }

  @PostMapping("/{id}/approve")
  public Result<ExpenseClaimView> approve(
      @PathVariable long id,
      @Valid @RequestBody FinanceRequests.VersionedExpenseClaim request,
      @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(expenseClaimService.approve(id, operator.uid(), request.version()));
  }

  @PostMapping("/{id}/reject")
  public Result<ExpenseClaimView> reject(
      @PathVariable long id,
      @Valid @RequestBody FinanceRequests.RejectExpenseClaim request,
      @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(
        expenseClaimService.reject(id, operator.uid(), request.reason(), request.version()));
  }

  @PostMapping("/{id}/cancel")
  public Result<ExpenseClaimView> cancel(
      @PathVariable long id,
      @Valid @RequestBody FinanceRequests.VersionedExpenseClaim request,
      @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(expenseClaimService.cancel(id, operator.uid(), request.version()));
  }
}
