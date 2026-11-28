package com.spe.context.quality.internal.web;

import com.spe.common.page.PageResult;
import com.spe.common.security.AuthenticatedOperator;
import com.spe.common.web.Result;
import com.spe.context.quality.internal.QualityRecallNoticeService;
import com.spe.context.quality.internal.QualityRecallNoticeView;
import com.spe.context.quality.internal.QualityRecallService;
import com.spe.context.quality.internal.QualityRecallView;
import com.spe.context.quality.internal.web.dto.QualityRecallRequests;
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

/** 质量召回（docs/erp/37 §4.5、QMS-015）。 */
@RestController
@RequestMapping("/api/quality/recalls")
@PreAuthorize("hasAnyRole('ADMIN','MANAGER')")
@Validated
@RequiredArgsConstructor
public class QualityRecallController {

  private final QualityRecallService recallService;
  private final QualityRecallNoticeService noticeService;

  @GetMapping
  public Result<PageResult<QualityRecallView>> list(
      @RequestParam(defaultValue = "1") @Min(1) int page,
      @RequestParam(defaultValue = "10") @Min(1) @Max(100) int size,
      @RequestParam(required = false) Long companyId,
      @RequestParam(required = false) @Size(max = 16) String status,
      @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(recallService.page(page, size, companyId, status, operator.uid()));
  }

  @PostMapping
  public Result<QualityRecallView> create(
      @Valid @RequestBody QualityRecallRequests.Create request,
      @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(
        recallService.create(
            operator.uid(),
            request.companyId(),
            request.itemId(),
            request.lotNo(),
            request.supplierId(),
            request.reason()));
  }

  @PostMapping("/{id}/close")
  public Result<QualityRecallView> close(
      @PathVariable long id,
      @Valid @RequestBody QualityRecallRequests.Close request,
      @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(recallService.close(id, request.disposition(), operator.uid()));
  }

  @PostMapping("/{id}/cancel")
  public Result<QualityRecallView> cancel(
      @PathVariable long id,
      @Valid @RequestBody(required = false) QualityRecallRequests.Cancel request,
      @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(recallService.cancel(id, request == null ? null : request.reason(), operator.uid()));
  }

  @GetMapping("/{id}/notices")
  public Result<List<QualityRecallNoticeView>> notices(
      @PathVariable long id, @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(noticeService.list(id, operator.uid()));
  }

  @PostMapping("/{id}/notices/generate")
  public Result<List<QualityRecallNoticeView>> generateNotices(
      @PathVariable long id, @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(noticeService.generate(id, operator.uid()));
  }

  @PostMapping("/{id}/notices/{noticeId}/send")
  public Result<QualityRecallNoticeView> sendNotice(
      @PathVariable long id,
      @PathVariable long noticeId,
      @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(noticeService.markSent(id, noticeId, operator.uid()));
  }

  @PostMapping("/{id}/notices/{noticeId}/ack")
  public Result<QualityRecallNoticeView> acknowledgeNotice(
      @PathVariable long id,
      @PathVariable long noticeId,
      @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(noticeService.acknowledge(id, noticeId, operator.uid()));
  }
}
