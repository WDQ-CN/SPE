package com.spe.context.masterdata.internal.web;

import com.spe.common.page.PageResult;
import com.spe.common.security.AuthenticatedOperator;
import com.spe.common.web.Result;
import com.spe.context.masterdata.api.CurrencyRateType;
import com.spe.context.masterdata.internal.CurrencyRateService;
import com.spe.context.masterdata.internal.CurrencyRateView;
import com.spe.context.masterdata.internal.web.dto.ChangeMasterDataStatusRequest;
import com.spe.context.masterdata.internal.web.dto.CreateCurrencyRateRequest;
import com.spe.context.masterdata.internal.web.dto.UpdateCurrencyRateRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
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

/** 汇率主数据接口（docs/erp/31 §4）。 */
@RestController
@RequestMapping("/api/masterdata/currency-rates")
@PreAuthorize("hasAnyRole('ADMIN','MANAGER')")
@Validated
@RequiredArgsConstructor
public class CurrencyRateController {

  private final CurrencyRateService rateService;

  @GetMapping
  public Result<PageResult<CurrencyRateView>> list(
      @RequestParam(defaultValue = "1") int page,
      @RequestParam(defaultValue = "10") int size,
      @RequestParam @Positive(message = "公司参数不合法") long companyId,
      @RequestParam(required = false) @Size(max = 3, message = "币种长度不得超过 3") String currency,
      @RequestParam(required = false) CurrencyRateType rateType,
      @RequestParam(required = false) @Size(max = 16, message = "状态长度不得超过 16") String status,
      @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(
        rateService.page(page, size, companyId, currency, rateType, status, operator.uid()));
  }

  @PostMapping
  public Result<CurrencyRateView> create(
      @Valid @RequestBody CreateCurrencyRateRequest request,
      @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(
        rateService.create(
            operator.uid(),
            request.companyId(),
            request.currency(),
            request.rateType(),
            request.rate(),
            request.validFrom(),
            request.source()));
  }

  @PutMapping("/{id}")
  public Result<CurrencyRateView> update(
      @PathVariable long id,
      @Valid @RequestBody UpdateCurrencyRateRequest request,
      @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(
        rateService.update(
            id,
            request.rate(),
            request.validFrom(),
            request.source(),
            request.version(),
            operator.uid()));
  }

  @PutMapping("/{id}/status")
  public Result<Void> changeStatus(
      @PathVariable long id,
      @Valid @RequestBody ChangeMasterDataStatusRequest request,
      @AuthenticationPrincipal AuthenticatedOperator operator) {
    rateService.changeStatus(id, request.status(), request.version(), operator.uid());
    return Result.ok();
  }
}
