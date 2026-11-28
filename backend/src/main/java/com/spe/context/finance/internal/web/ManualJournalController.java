package com.spe.context.finance.internal.web;

import com.spe.common.security.AuthenticatedOperator;
import com.spe.common.web.Result;
import com.spe.context.finance.internal.JournalEntryView;
import com.spe.context.finance.internal.ManualJournalLineCommand;
import com.spe.context.finance.internal.ManualJournalService;
import com.spe.context.finance.internal.web.dto.FinanceRequests;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 手工凭证（docs/erp/34：已过账不可改删，更正走红冲）。 */
@RestController
@RequestMapping("/api/finance/manual-journals")
@PreAuthorize("hasAnyRole('ADMIN','MANAGER')")
@RequiredArgsConstructor
public class ManualJournalController {

  private final ManualJournalService manualJournalService;

  @PostMapping
  public Result<JournalEntryView> post(
      @Valid @RequestBody FinanceRequests.CreateManualJournal request,
      @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(
        manualJournalService.post(
            operator.uid(),
            request.companyId(),
            request.entryDate(),
            request.currency(),
            request.description(),
            request.reason(),
            request.lines().stream()
                .map(
                    line ->
                        new ManualJournalLineCommand(
                            line.accountId(), line.debit(), line.credit(), line.description()))
                .toList()));
  }
}
