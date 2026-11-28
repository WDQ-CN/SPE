package com.spe.context.sales.internal.web;

import com.spe.common.web.Result;
import com.spe.context.sales.internal.SalesPriceListGuard;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.math.BigDecimal;
import java.time.LocalDate;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 销售价目表取价（docs/erp/35）：有有效售价时返回价格，否则 found=false。 */
@RestController
@RequestMapping("/api/sales/prices")
@PreAuthorize("hasAnyRole('ADMIN','MANAGER')")
@Validated
@RequiredArgsConstructor
public class SalesPriceController {

  private final SalesPriceListGuard priceListGuard;

  @GetMapping
  public Result<Lookup> lookup(
      @RequestParam @Min(1) long itemId,
      @RequestParam String uom,
      @RequestParam @NotNull @DecimalMin("0.000001") BigDecimal qty,
      @RequestParam @Pattern(regexp = "[A-Za-z]{3}") String currency,
      @RequestParam(required = false) LocalDate date) {
    return Result.ok(
        priceListGuard
            .lookup(
                itemId,
                uom,
                qty,
                currency.toUpperCase(),
                date == null ? LocalDate.now() : date)
            .map(price -> new Lookup(true, price))
            .orElse(new Lookup(false, null)));
  }

  public record Lookup(boolean found, BigDecimal price) {}
}
