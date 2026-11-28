package com.spe.context.sales.internal;

import com.spe.common.web.BizException;
import com.spe.common.web.ErrorCode;
import com.spe.context.masterdata.api.MasterDataQueryFacade;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** 销售价目表取价与底价校验（docs/erp/35）：有有效售价时，行单价不得低于价目表。 */
@Component
@RequiredArgsConstructor
public class SalesPriceListGuard {

  private final MasterDataQueryFacade masterDataQueryFacade;

  public Optional<BigDecimal> lookup(
      long itemId, String uom, BigDecimal qty, String currency, LocalDate date) {
    return masterDataQueryFacade.findSalesPrice(itemId, uom, qty, currency, date);
  }

  void ensureAtLeastListPrice(
      String currency, List<SalesSupport.CalculatedLine> lines, LocalDate date) {
    for (SalesSupport.CalculatedLine line : lines) {
      BigDecimal listPrice =
          lookup(line.itemId(), line.uom(), line.qty(), currency, date).orElse(null);
      if (listPrice != null && line.unitPrice().compareTo(listPrice) < 0) {
        throw new BizException(
            ErrorCode.SALES_PRICE_BELOW_LIST,
            "物料 #" + line.itemId() + " 单价 " + line.unitPrice() + " 低于价目表 " + listPrice);
      }
    }
  }
}
