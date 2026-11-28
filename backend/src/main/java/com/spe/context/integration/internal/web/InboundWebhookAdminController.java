package com.spe.context.integration.internal.web;

import com.spe.common.page.PageResult;
import com.spe.common.security.AuthenticatedOperator;
import com.spe.common.web.Result;
import com.spe.context.integration.internal.InboundWebhookEventView;
import com.spe.context.integration.internal.InboundWebhookService;
import com.spe.context.integration.internal.InboundWebhookSourceView;
import com.spe.context.integration.internal.web.dto.InboundWebhookRequests;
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

/** 入站 Webhook 来源与事件管理（docs/erp/40）。 */
@RestController
@RequestMapping("/api/integrations")
@PreAuthorize("hasAnyRole('ADMIN','MANAGER')")
@Validated
@RequiredArgsConstructor
public class InboundWebhookAdminController {

  private final InboundWebhookService inboundService;

  @GetMapping("/inbound-sources")
  public Result<PageResult<InboundWebhookSourceView>> sources(
      @RequestParam long companyId,
      @RequestParam(defaultValue = "1") @Min(1) int page,
      @RequestParam(defaultValue = "10") @Min(1) @Max(100) int size,
      @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(inboundService.pageSources(companyId, page, size, operator.uid()));
  }

  @PostMapping("/inbound-sources")
  public Result<InboundWebhookSourceView> create(
      @Valid @RequestBody InboundWebhookRequests.CreateSource request,
      @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(
        inboundService.createSource(
            operator.uid(), request.companyId(), request.source(), request.secret()));
  }

  @PutMapping("/inbound-sources/{id}/status")
  public Result<InboundWebhookSourceView> changeStatus(
      @PathVariable long id,
      @Valid @RequestBody InboundWebhookRequests.ChangeStatus request,
      @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(
        inboundService.changeStatus(id, request.status(), request.version(), operator.uid()));
  }

  @GetMapping("/inbound-events")
  public Result<PageResult<InboundWebhookEventView>> events(
      @RequestParam long sourceId,
      @RequestParam(defaultValue = "1") @Min(1) int page,
      @RequestParam(defaultValue = "10") @Min(1) @Max(100) int size,
      @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(inboundService.pageEvents(sourceId, page, size, operator.uid()));
  }
}
