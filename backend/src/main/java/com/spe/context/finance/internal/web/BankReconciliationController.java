package com.spe.context.finance.internal.web;

import com.spe.common.page.PageResult;
import com.spe.common.security.AuthenticatedOperator;
import com.spe.common.web.Result;
import com.spe.context.finance.internal.BankReconciliationService;
import com.spe.context.finance.internal.BankStatementView;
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

/** 银行对账（V1068；docs/erp/34 FIN-016）。 */
@RestController
@RequestMapping("/api/finance/bank-statements")
@PreAuthorize("hasAnyRole('ADMIN','MANAGER')")
@Validated
@RequiredArgsConstructor
public class BankReconciliationController {

  private final BankReconciliationService reconciliationService;

  @GetMapping
  public Result<PageResult<BankStatementView>> list(
      @RequestParam(defaultValue = "1") @Min(1) int page,
      @RequestParam(defaultValue = "10") @Min(1) @Max(100) int size,
      @RequestParam(required = false) Long companyId,
      @RequestParam(required = false) @Size(max = 16) String status,
      @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(reconciliationService.page(page, size, companyId, status, operator.uid()));
  }

  @GetMapping("/{id}")
  public Result<BankStatementView> detail(
      @PathVariable long id, @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(reconciliationService.detail(id, operator.uid()));
  }

  @PostMapping
  public Result<BankStatementView> create(
      @Valid @RequestBody FinanceRequests.CreateBankStatement request,
      @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(
        reconciliationService.create(
            operator.uid(),
            request.companyId(),
            request.accountName(),
            request.currency(),
            request.periodStart(),
            request.periodEnd(),
            request.openingBalance(),
            request.closingBalance(),
            request.lines().stream()
                .map(
                    line ->
                        new BankReconciliationService.LineCommand(
                            line.txnDate(),
                            line.direction(),
                            line.amount(),
                            line.reference(),
                            line.counterparty()))
                .toList()));
  }

  @PostMapping("/lines/{lineId}/match")
  public Result<BankStatementView> match(
      @PathVariable long lineId,
      @Valid @RequestBody FinanceRequests.MatchBankLine request,
      @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(
        reconciliationService.match(
            lineId, request.targetType(), request.targetId(), operator.uid()));
  }

  @PostMapping("/lines/{lineId}/unmatch")
  public Result<BankStatementView> unmatch(
      @PathVariable long lineId, @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(reconciliationService.unmatch(lineId, operator.uid()));
  }

  @PostMapping("/{id}/auto-match")
  public Result<BankStatementView> autoMatch(
      @PathVariable long id, @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(reconciliationService.autoMatch(id, operator.uid()));
  }

  @PostMapping("/{id}/close")
  public Result<BankStatementView> close(
      @PathVariable long id,
      @Valid @RequestBody FinanceRequests.VersionedBankStatement request,
      @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(reconciliationService.close(id, request.version(), operator.uid()));
  }
}
