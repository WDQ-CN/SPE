package com.spe.context.manufacturing.internal;

import com.spe.common.web.BizException;
import com.spe.common.web.ErrorCode;
import com.spe.context.inventory.api.InventoryAvailabilityFacade;
import com.spe.context.masterdata.api.CompanyBrief;
import com.spe.context.masterdata.api.ItemBrief;
import com.spe.context.masterdata.api.MasterDataQueryFacade;
import com.spe.context.procurement.api.ProcurementSupplyFacade;
import com.spe.context.sales.api.SalesDemandFacade;
import com.spe.context.sales.api.SalesDemandLine;
import com.spe.context.system.api.AuditAction;
import com.spe.context.system.api.AuditFacade;
import com.spe.context.system.api.AuditTargetType;
import com.spe.context.system.api.DataScope;
import com.spe.context.system.api.DataScopeFacade;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 需求预测与 S&OP 供需对比（docs/erp/36、MFG-010）。 */
@Service
@RequiredArgsConstructor
public class DemandForecastService {

  private final DemandForecastMapper forecastMapper;
  private final WorkOrderMapper workOrderMapper;
  private final MasterDataQueryFacade masterDataQueryFacade;
  private final SalesDemandFacade salesDemandFacade;
  private final ProcurementSupplyFacade procurementSupplyFacade;
  private final InventoryAvailabilityFacade inventoryAvailabilityFacade;
  private final AuditFacade auditFacade;
  private final DataScopeFacade dataScopeFacade;

  @Transactional
  public DemandForecastView upsert(
      long operatorId, long companyId, long itemId, String period, BigDecimal qty) {
    ensureCompany(companyId, operatorId);
    masterDataQueryFacade
        .findCompany(companyId)
        .filter(CompanyBrief::active)
        .orElseThrow(() -> new BizException(ErrorCode.COMPANY_NOT_FOUND));
    masterDataQueryFacade
        .findItem(itemId)
        .filter(ItemBrief::active)
        .orElseThrow(() -> new BizException(ErrorCode.ITEM_NOT_FOUND));
    String normalizedPeriod = normalizePeriod(period);
    if (qty == null || qty.signum() < 0) {
      throw new BizException(ErrorCode.DEMAND_FORECAST_INVALID, "预测数量不能为负");
    }
    BigDecimal normalizedQty = qty.setScale(6, RoundingMode.HALF_UP);
    forecastMapper.upsert(companyId, itemId, normalizedPeriod, normalizedQty, operatorId);
    auditFacade.record(
        AuditAction.DEMAND_FORECAST_UPSERT,
        AuditTargetType.DEMAND_FORECAST,
        itemId,
        Map.of(
            "companyId", companyId,
            "itemId", itemId,
            "period", normalizedPeriod,
            "qty", normalizedQty));
    DemandForecast saved =
        forecastMapper
            .findOne(companyId, itemId, normalizedPeriod)
            .orElseThrow(() -> new BizException(ErrorCode.DEMAND_FORECAST_INVALID));
    ItemBrief item = masterDataQueryFacade.findItem(itemId).orElse(null);
    return new DemandForecastView(
        saved.getId(),
        companyId,
        itemId,
        item == null ? null : item.code(),
        item == null ? null : item.name(),
        normalizedPeriod,
        saved.getQty(),
        saved.getVersion(),
        saved.getUpdatedAt());
  }

  @Transactional(readOnly = true)
  public List<DemandForecastView> list(
      long companyId, String period, Long itemId, long operatorId) {
    DataScope scope = dataScopeFacade.scopeOf(operatorId);
    if (!scope.isAll() && !scope.allowsCompany(companyId)) {
      throw new BizException(ErrorCode.DATA_SCOPE_DENIED);
    }
    Long effectiveCompany = scope.enforceCompany(companyId);
    String normalizedPeriod = normalizePeriod(period);
    List<DemandForecast> rows =
        forecastMapper.findByPeriod(effectiveCompany, normalizedPeriod, itemId);
    Map<Long, ItemBrief> items =
        rows.isEmpty()
            ? Map.of()
            : masterDataQueryFacade
                .findItems(rows.stream().map(DemandForecast::getItemId).distinct().toList())
                .stream()
                .collect(Collectors.toMap(ItemBrief::id, Function.identity()));
    return rows.stream()
        .map(
            row -> {
              ItemBrief item = items.get(row.getItemId());
              return new DemandForecastView(
                  row.getId(),
                  row.getCompanyId(),
                  row.getItemId(),
                  item == null ? null : item.code(),
                  item == null ? null : item.name(),
                  row.getPeriod(),
                  row.getQty(),
                  row.getVersion(),
                  row.getUpdatedAt());
            })
        .toList();
  }

  @Transactional(readOnly = true)
  public SopSummaryView summary(long companyId, String period, long operatorId) {
    ensureCompany(companyId, operatorId);
    masterDataQueryFacade
        .findCompany(companyId)
        .filter(CompanyBrief::active)
        .orElseThrow(() -> new BizException(ErrorCode.COMPANY_NOT_FOUND));
    String normalizedPeriod = normalizePeriod(period);
    List<DemandForecast> forecasts =
        forecastMapper.findByPeriod(companyId, normalizedPeriod, null);
    Map<Long, BigDecimal> forecastByItem =
        forecasts.stream()
            .collect(
                Collectors.toMap(
                    DemandForecast::getItemId,
                    DemandForecast::getQty,
                    (left, right) -> left));
    Map<Long, BigDecimal> demandByItem =
        salesDemandFacade.openDemand(companyId).stream()
            .collect(
                Collectors.toMap(
                    SalesDemandLine::itemId,
                    SalesDemandLine::qty,
                    (left, right) -> left.add(right)));
    Set<Long> itemIds = new LinkedHashSet<>(forecastByItem.keySet());
    itemIds.addAll(demandByItem.keySet());
    if (itemIds.isEmpty()) {
      return new SopSummaryView(
          companyId, normalizedPeriod, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, List.of());
    }
    Map<Long, BigDecimal> available =
        inventoryAvailabilityFacade.availableQtyByCompany(companyId, itemIds);
    Map<Long, BigDecimal> openPurchase =
        procurementSupplyFacade.openOrderQtyByCompany(companyId, itemIds);
    Map<Long, BigDecimal> openWorkOrder =
        workOrderMapper.sumOpenSupplyByCompany(companyId).stream()
            .filter(row -> itemIds.contains(row.itemId()))
            .collect(Collectors.toMap(WorkOrderMapper.OpenSupplyRow::itemId, WorkOrderMapper.OpenSupplyRow::qty));
    Map<Long, ItemBrief> items =
        masterDataQueryFacade.findItems(itemIds).stream()
            .collect(Collectors.toMap(ItemBrief::id, Function.identity()));

    List<SopSummaryView.Item> rows = new ArrayList<>();
    BigDecimal totalForecast = BigDecimal.ZERO;
    BigDecimal totalSupply = BigDecimal.ZERO;
    BigDecimal totalGap = BigDecimal.ZERO;
    for (Long itemId : itemIds) {
      ItemBrief item = items.get(itemId);
      BigDecimal forecast = forecastByItem.getOrDefault(itemId, BigDecimal.ZERO);
      BigDecimal availableQty = available.getOrDefault(itemId, BigDecimal.ZERO);
      BigDecimal purchaseQty = openPurchase.getOrDefault(itemId, BigDecimal.ZERO);
      BigDecimal workOrderQty = openWorkOrder.getOrDefault(itemId, BigDecimal.ZERO);
      BigDecimal supply = availableQty.add(purchaseQty).add(workOrderQty);
      BigDecimal gap = forecast.subtract(supply);
      rows.add(
          new SopSummaryView.Item(
              itemId,
              item == null ? null : item.code(),
              item == null ? null : item.name(),
              forecast,
              demandByItem.getOrDefault(itemId, BigDecimal.ZERO),
              availableQty,
              purchaseQty,
              workOrderQty,
              supply,
              gap,
              gap.signum() > 0 ? "SHORTAGE" : "BALANCED"));
      totalForecast = totalForecast.add(forecast);
      totalSupply = totalSupply.add(supply);
      totalGap = totalGap.add(gap);
    }
    rows.sort(
        java.util.Comparator.comparing(
            row -> row.itemCode() == null ? "" : row.itemCode()));
    return new SopSummaryView(
        companyId, normalizedPeriod, totalForecast, totalSupply, totalGap, rows);
  }

  /**
   * 预测准确率回算（MFG-010）：预测 vs 实际发货，按物料+月份对齐。
   *
   * <p>MAPE = 有实际行的 |预测−实际|/实际 均值；bias = Σ(预测−实际)/Σ实际；
   * MISS（有实际无预测）计入 MAPE 100%，EXCESS（有预测无发货）不计入 MAPE 但列入行明细。
   */
  @Transactional(readOnly = true)
  public ForecastAccuracyView accuracy(
      long companyId, String fromPeriod, String toPeriod, long operatorId) {
    ensureCompany(companyId, operatorId);
    masterDataQueryFacade
        .findCompany(companyId)
        .filter(CompanyBrief::active)
        .orElseThrow(() -> new BizException(ErrorCode.COMPANY_NOT_FOUND));
    String from = normalizePeriod(fromPeriod);
    String to = normalizePeriod(toPeriod);
    if (from.compareTo(to) > 0) {
      throw new BizException(ErrorCode.DEMAND_FORECAST_INVALID, "起始期间不能晚于结束期间");
    }
    Map<String, BigDecimal> forecastByKey = new java.util.HashMap<>();
    Set<Long> itemIds = new LinkedHashSet<>();
    for (DemandForecast forecast : forecastMapper.findByPeriodRange(companyId, from, to)) {
      forecastByKey.put(key(forecast.getItemId(), forecast.getPeriod()), forecast.getQty());
      itemIds.add(forecast.getItemId());
    }
    Map<String, BigDecimal> actualByKey = new java.util.HashMap<>();
    for (com.spe.context.sales.api.SalesShippedPeriod shipped :
        salesDemandFacade.shippedByPeriod(companyId, from, to)) {
      actualByKey.put(key(shipped.itemId(), shipped.period()), shipped.qty());
      itemIds.add(shipped.itemId());
    }
    Map<Long, ItemBrief> items =
        itemIds.isEmpty()
            ? Map.of()
            : masterDataQueryFacade
                .findItems(itemIds.stream().toList())
                .stream()
                .collect(Collectors.toMap(ItemBrief::id, Function.identity()));
    LinkedHashSet<String> keys = new LinkedHashSet<>(forecastByKey.keySet());
    keys.addAll(actualByKey.keySet());
    List<ForecastAccuracyView.Row> rows = new ArrayList<>();
    BigDecimal apeSum = BigDecimal.ZERO;
    int comparable = 0;
    BigDecimal totalForecast = BigDecimal.ZERO;
    BigDecimal totalActual = BigDecimal.ZERO;
    for (String key : keys) {
      int split = key.lastIndexOf('#');
      long itemId = Long.parseLong(key.substring(0, split));
      String period = key.substring(split + 1);
      BigDecimal forecast = forecastByKey.getOrDefault(key, BigDecimal.ZERO);
      BigDecimal actual = actualByKey.getOrDefault(key, BigDecimal.ZERO);
      BigDecimal error = forecast.subtract(actual);
      String status = "MATCHED";
      BigDecimal ape = null;
      if (actual.signum() > 0) {
        ape = error.abs().divide(actual, 4, RoundingMode.HALF_UP);
        apeSum = apeSum.add(ape);
        comparable++;
        totalForecast = totalForecast.add(forecast);
        totalActual = totalActual.add(actual);
      } else if (forecast.signum() > 0) {
        status = "EXCESS";
      }
      if (forecast.signum() == 0 && actual.signum() > 0) {
        status = "MISS";
      }
      ItemBrief item = items.get(itemId);
      rows.add(
          new ForecastAccuracyView.Row(
              itemId,
              item == null ? null : item.code(),
              item == null ? null : item.name(),
              period,
              forecast,
              actual,
              error,
              ape,
              status));
    }
    rows.sort(
        java.util.Comparator.comparing(ForecastAccuracyView.Row::period)
            .thenComparing(row -> row.itemCode() == null ? "" : row.itemCode()));
    BigDecimal mape =
        comparable == 0
            ? BigDecimal.ZERO
            : apeSum.divide(BigDecimal.valueOf(comparable), 4, RoundingMode.HALF_UP);
    BigDecimal bias =
        totalActual.signum() == 0
            ? BigDecimal.ZERO
            : totalForecast
                .subtract(totalActual)
                .divide(totalActual, 4, RoundingMode.HALF_UP);
    return new ForecastAccuracyView(companyId, from, to, mape, bias, comparable, rows);
  }

  private static String key(long itemId, String period) {
    return itemId + "#" + period;
  }

  private void ensureCompany(long companyId, long operatorId) {
    if (!dataScopeFacade.scopeOf(operatorId).allowsCompany(companyId)) {
      throw new BizException(ErrorCode.DATA_SCOPE_DENIED);
    }
  }

  private static String normalizePeriod(String period) {
    if (period == null || !period.matches("\\d{4}-(0[1-9]|1[0-2])")) {
      throw new BizException(ErrorCode.DEMAND_FORECAST_INVALID, "期间格式必须为 YYYY-MM");
    }
    int year = Integer.parseInt(period.substring(0, 4));
    if (year < LocalDate.now().getYear() - 5 || year > LocalDate.now().getYear() + 10) {
      throw new BizException(ErrorCode.DEMAND_FORECAST_INVALID, "期间超出允许范围");
    }
    return period;
  }
}
