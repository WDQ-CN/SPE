package com.spe.context.quality.internal.web;

import com.spe.common.page.PageResult;
import com.spe.common.security.AuthenticatedOperator;
import com.spe.common.web.Result;
import com.spe.context.quality.internal.QualityDocumentService;
import com.spe.context.quality.internal.QualityDocumentSummaryView;
import com.spe.context.quality.internal.QualityDocumentView;
import com.spe.context.quality.internal.web.dto.CreateQualityDocumentRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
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

/** CoA/CoC 质量文件（docs/erp/37、QMS-010）。 */
@RestController
@RequestMapping("/api/quality/documents")
@PreAuthorize("hasAnyRole('ADMIN','MANAGER')")
@Validated
@RequiredArgsConstructor
public class QualityDocumentController {

  private final QualityDocumentService documentService;

  @GetMapping
  public Result<PageResult<QualityDocumentSummaryView>> list(
      @RequestParam(defaultValue = "1") @Min(1) int page,
      @RequestParam(defaultValue = "10") @Min(1) @Max(100) int size,
      @RequestParam(required = false) Long companyId,
      @RequestParam(required = false) @Size(max = 16) String type,
      @RequestParam(required = false) @Size(max = 16) String status,
      @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(documentService.page(page, size, companyId, type, status, operator.uid()));
  }

  @PostMapping
  public Result<QualityDocumentView> create(
      @Valid @RequestBody CreateQualityDocumentRequest request,
      @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(
        documentService.create(
            operator.uid(),
            request.companyId(),
            request.docType(),
            request.itemId(),
            request.lotNo(),
            request.supplierId(),
            request.customerId(),
            request.referenceType(),
            request.referenceId(),
            request.issuedTo(),
            request.issueDate(),
            request.remarks(),
            request.lines().stream()
                .map(
                    line ->
                        new QualityDocumentView.Line(
                            line.name(), line.spec(), line.result(), line.unit()))
                .toList()));
  }

  @GetMapping("/{id}")
  public Result<QualityDocumentView> detail(
      @PathVariable long id, @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(documentService.detail(id, operator.uid()));
  }

  @PostMapping("/{id}/cancel")
  public Result<QualityDocumentView> cancel(
      @PathVariable long id, @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(documentService.cancel(id, operator.uid()));
  }

  @GetMapping("/{id}/download")
  public ResponseEntity<String> download(
      @PathVariable long id, @AuthenticationPrincipal AuthenticatedOperator operator) {
    QualityDocumentService.Html html = documentService.html(id, operator.uid());
    return ResponseEntity.ok()
        .header(
            HttpHeaders.CONTENT_DISPOSITION,
            ContentDisposition.attachment().filename(html.filename()).build().toString())
        .contentType(MediaType.parseMediaType("text/html;charset=UTF-8"))
        .body(html.content());
  }
}
