package com.spe.context.analytics.internal;

import com.spe.common.period.Quarters;

import com.spe.common.sql.SqlKeywords;
import com.spe.common.web.BizException;
import com.spe.common.web.ErrorCode;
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

/**
 * 分析看板（01 B1/B2/B4/B5；M5 W4）。
 *
 * <p>口径（22 §2 D3/D6）：只读 `EFFECTIVE`；周期按 `(year, quarter)`；**环比只认上一个日历季度**
 * （跨年 Q1→上一年 Q4；该季度无结果 ⇒ null，不跨缺口回溯）；趋势按**维度名并集**、缺口 null；
 * 分类/等级过滤只作用于排行，且分类为空的供应商不会被误吞。
 */
@Service
@RequiredArgsConstructor
public class AnalyticsService {

  private static final Set<String> GRADES = Set.of("A", "B", "C", "D");
  private static final List<String> GRADE_ORDER = List.of("A", "B", "C", "D");

  private final AnalyticsQueryMapper mapper;
  private final DataScopeFacade dataScopeFacade;

  @Transactional(readOnly = true)
  public List<AnalyticsViews.Period> periods() {
    return mapper.findPeriods().stream()
        .map(row -> new AnalyticsViews.Period(row.getYear(), row.getQuarter()))
        .toList();
  }

  @Transactional(readOnly = true)
  public List<AnalyticsViews.SupplierOption> suppliers(String keyword) {
    String like =
        keyword == null || keyword.isBlank() ? null : SqlKeywords.escapeLike(keyword.trim());
    return mapper.findSuppliersWithResults(like).stream()
        .map(
            row ->
                new AnalyticsViews.SupplierOption(
                    row.getId(), row.getCode(), row.getName(), row.getCategory()))
        .toList();
  }

  @Transactional(readOnly = true)
  public AnalyticsViews.Trend trend(long supplierId) {
    AnalyticsQueryMapper.SupplierRow supplier =
        mapper
            .findSupplier(supplierId)
            .orElseThrow(() -> new BizException(ErrorCode.SUPPLIER_NOT_FOUND));
    List<AnalyticsQueryMapper.TrendPointRow> points = mapper.findTrendPoints(supplierId);
    if (points.isEmpty()) {
      return new AnalyticsViews.Trend(
          supplierId, supplier.getCode(), supplier.getName(), List.of());
    }
    Map<Long, List<AnalyticsQueryMapper.SnapshotRow>> snapshots =
        mapper
            .findSnapshots(points.stream().map(AnalyticsQueryMapper.TrendPointRow::getTaskSupplierId).toList())
            .stream()
            .collect(Collectors.groupingBy(AnalyticsQueryMapper.SnapshotRow::getTaskSupplierId));

    // 维度名并集：按首次出现的顺序（跨版本模板可能维度不同；缺口补 null）
    Set<String> dimensionNames = new LinkedHashSet<>();
    for (AnalyticsQueryMapper.TrendPointRow point : points) {
      for (AnalyticsQueryMapper.SnapshotRow row :
          snapshots.getOrDefault(point.getTaskSupplierId(), List.of())) {
        dimensionNames.add(row.getDimensionName());
      }
    }

    List<AnalyticsViews.TrendPoint> result = new ArrayList<>(points.size());
    for (AnalyticsQueryMapper.TrendPointRow point : points) {
      Map<String, AnalyticsQueryMapper.SnapshotRow> byName =
          snapshots.getOrDefault(point.getTaskSupplierId(), List.of()).stream()
              .collect(
                  Collectors.toMap(
                      AnalyticsQueryMapper.SnapshotRow::getDimensionName,
                      Function.identity(),
                      (left, right) -> right));
      List<AnalyticsViews.DimensionPoint> dimensions = new ArrayList<>(dimensionNames.size());
      for (String name : dimensionNames) {
        AnalyticsQueryMapper.SnapshotRow row = byName.get(name);
        dimensions.add(
            new AnalyticsViews.DimensionPoint(
                name, row == null ? null : row.getScore(), row == null ? null : row.getGrade()));
      }
      result.add(
          new AnalyticsViews.TrendPoint(
              point.getYear(),
              point.getQuarter(),
              point.getTotalScore(),
              point.getTotalGrade(),
              dimensions));
    }
    return new AnalyticsViews.Trend(
        supplierId, supplier.getCode(), supplier.getName(), result);
  }

  @Transactional(readOnly = true)
  public AnalyticsViews.Ranking ranking(int year, int quarter, String category, String grade) {
    String gradeFilter = normalizeGrade(grade);
    String categoryFilter = category == null || category.isBlank() ? null : category.trim();
    List<AnalyticsQueryMapper.RankingRow> rows =
        mapper.findRanking(year, quarter, categoryFilter, gradeFilter);
    if (rows.isEmpty()) {
      return new AnalyticsViews.Ranking(year, quarter, List.of());
    }
    int[] previous = Quarters.previous(year, quarter);
    Map<Long, BigDecimal> previousScores =
        mapper.findPeriodScores(previous[0], previous[1]).stream()
            .collect(
                Collectors.toMap(
                    AnalyticsQueryMapper.ScoreRow::getSupplierId,
                    AnalyticsQueryMapper.ScoreRow::getTotalScore,
                    (left, right) -> right));
    List<AnalyticsViews.RankingRow> result = new ArrayList<>(rows.size());
    for (AnalyticsQueryMapper.RankingRow row : rows) {
      BigDecimal before = previousScores.get(row.getSupplierId());
      BigDecimal delta =
          before == null || row.getTotalScore() == null
              ? null
              : row.getTotalScore().subtract(before);
      result.add(
          new AnalyticsViews.RankingRow(
              row.getSupplierId(),
              row.getCode(),
              row.getName(),
              row.getCategory(),
              row.getTotalScore(),
              row.getTotalGrade(),
              before,
              previous[0],
              previous[1],
              delta));
    }
    return new AnalyticsViews.Ranking(year, quarter, result);
  }

  /** 等级分布：固定 A/B/C/D 四条（0 也返回，前端不用补空）。 */
  @Transactional(readOnly = true)
  public List<AnalyticsViews.GradeCount> gradeDistribution(int year, int quarter) {
    Map<String, Long> counts =
        mapper.findGradeCounts(year, quarter).stream()
            .collect(
                Collectors.toMap(
                    AnalyticsQueryMapper.GradeCountRow::getGrade,
                    AnalyticsQueryMapper.GradeCountRow::getCnt,
                    (left, right) -> right));
    return GRADE_ORDER.stream()
        .map(grade -> new AnalyticsViews.GradeCount(grade, counts.getOrDefault(grade, 0L)))
        .toList();
  }

  @Transactional(readOnly = true)
  public AnalyticsViews.Compare compare(int year, int quarter, List<Long> supplierIds) {
    List<Long> requested =
        supplierIds == null
            ? List.of()
            : supplierIds.stream().filter(java.util.Objects::nonNull).distinct().toList();
    if (requested.isEmpty()) {
      throw new BizException(ErrorCode.BAD_REQUEST, "请选择至少一个供应商");
    }
    List<AnalyticsQueryMapper.CompareRow> rows = mapper.findCompareRows(year, quarter, requested);
    Map<Long, AnalyticsQueryMapper.CompareRow> bySupplier =
        rows.stream()
            .collect(
                Collectors.toMap(
                    AnalyticsQueryMapper.CompareRow::getSupplierId,
                    Function.identity(),
                    (left, right) -> right));
    List<Long> missing =
        requested.stream().filter(id -> !bySupplier.containsKey(id)).toList();
    if (!missing.isEmpty()) {
      throw new BizException(
          ErrorCode.BAD_REQUEST,
          "以下供应商在该周期没有生效结果：" + missing.stream().map(id -> "id=" + id).collect(Collectors.joining("、")));
    }
    Map<Long, List<AnalyticsQueryMapper.SnapshotRow>> snapshots =
        mapper
            .findSnapshots(rows.stream().map(AnalyticsQueryMapper.CompareRow::getTaskSupplierId).toList())
            .stream()
            .collect(Collectors.groupingBy(AnalyticsQueryMapper.SnapshotRow::getTaskSupplierId));

    List<AnalyticsViews.CompareRow> result = new ArrayList<>(requested.size());
    for (Long supplierId : requested) {
      AnalyticsQueryMapper.CompareRow row = bySupplier.get(supplierId);
      List<AnalyticsViews.DimensionPoint> dimensions =
          snapshots.getOrDefault(row.getTaskSupplierId(), List.of()).stream()
              .map(
                  snapshot ->
                      new AnalyticsViews.DimensionPoint(
                          snapshot.getDimensionName(), snapshot.getScore(), snapshot.getGrade()))
              .toList();
      result.add(
          new AnalyticsViews.CompareRow(
              row.getSupplierId(),
              row.getCode(),
              row.getName(),
              row.getTotalScore(),
              row.getTotalGrade(),
              dimensions));
    }
    return new AnalyticsViews.Compare(year, quarter, result);
  }

  /**
   * 供应商 scorecard（QMS-012）：绩效取当期生效总分；质量 = 检验合格率 - 未关闭 NCR 罚分；
   * 交付 = 当期 PO 收货完成率。缺失维度不按 0 计，而是按可用权重归一，避免无检验/无采购被判低分。
   */
  @Transactional(readOnly = true)
  public AnalyticsViews.Scorecards scorecards(
      long companyId, int year, int quarter, long operatorId) {
    if (!dataScopeFacade.scopeOf(operatorId).allowsCompany(companyId)) {
      throw new BizException(ErrorCode.DATA_SCOPE_DENIED);
    }
    LocalDate start = LocalDate.of(year, (quarter - 1) * 3 + 1, 1);
    LocalDate end = start.plusMonths(3);
    List<AnalyticsQueryMapper.RankingRow> rankings = mapper.findRanking(year, quarter, null, null);
    Map<Long, AnalyticsQueryMapper.ScorecardInspectionRow> inspections =
        mapper
            .findScorecardInspections(companyId, start.atStartOfDay(), end.atStartOfDay())
            .stream()
            .collect(Collectors.toMap(AnalyticsQueryMapper.ScorecardInspectionRow::getSupplierId, Function.identity(), (l, r) -> r));
    Map<Long, AnalyticsQueryMapper.ScorecardNcrRow> ncrs =
        mapper.findScorecardNcrs(companyId, start.atStartOfDay(), end.atStartOfDay()).stream()
            .collect(Collectors.toMap(AnalyticsQueryMapper.ScorecardNcrRow::getSupplierId, Function.identity(), (l, r) -> r));
    Map<Long, AnalyticsQueryMapper.ScorecardDeliveryRow> deliveries =
        mapper
            .findScorecardDeliveries(companyId, start.atStartOfDay(), end.atStartOfDay())
            .stream()
            .collect(Collectors.toMap(AnalyticsQueryMapper.ScorecardDeliveryRow::getSupplierId, Function.identity(), (l, r) -> r));
    List<AnalyticsViews.ScorecardRow> rows = new ArrayList<>();
    for (AnalyticsQueryMapper.RankingRow ranking : rankings) {
      BigDecimal performance = money(ranking.getTotalScore());
      AnalyticsQueryMapper.ScorecardInspectionRow inspection = inspections.get(ranking.getSupplierId());
      AnalyticsQueryMapper.ScorecardNcrRow ncr = ncrs.get(ranking.getSupplierId());
      AnalyticsQueryMapper.ScorecardDeliveryRow delivery = deliveries.get(ranking.getSupplierId());
      long inspectionCount = inspection == null ? 0 : inspection.getInspections();
      long ncrCount = ncr == null ? 0 : ncr.getNcrTotal();
      long openNcr = ncr == null ? 0 : ncr.getNcrOpen();
      BigDecimal passRate =
          inspectionCount == 0
              ? null
              : BigDecimal.valueOf(inspection.getPassed())
                  .multiply(BigDecimal.valueOf(100))
                  .divide(BigDecimal.valueOf(inspectionCount), 2, RoundingMode.HALF_UP);
      BigDecimal quality = null;
      if (passRate != null) {
        BigDecimal penalty = BigDecimal.valueOf(Math.min(openNcr * 5, 30));
        quality = passRate.subtract(penalty).max(BigDecimal.ZERO);
      } else if (ncrCount > 0) {
        quality = BigDecimal.valueOf(100 - Math.min(openNcr * 10, 100)).max(BigDecimal.ZERO);
      }
      long poCount = delivery == null ? 0 : delivery.getPoTotal();
      BigDecimal deliveryRate =
          poCount == 0
              ? null
              : BigDecimal.valueOf(delivery.getPoCompleted())
                  .multiply(BigDecimal.valueOf(100))
                  .divide(BigDecimal.valueOf(poCount), 2, RoundingMode.HALF_UP);
      BigDecimal composite = composite(performance, quality, deliveryRate);
      rows.add(
          new AnalyticsViews.ScorecardRow(
              ranking.getSupplierId(),
              ranking.getCode(),
              ranking.getName(),
              ranking.getCategory(),
              performance,
              ranking.getTotalGrade(),
              quality,
              inspectionCount,
              passRate,
              ncrCount,
              openNcr,
              deliveryRate,
              poCount,
              deliveryRate,
              composite,
              risk(composite)));
    }
    rows.sort(
        (left, right) -> {
          BigDecimal a = left.compositeScore();
          BigDecimal b = right.compositeScore();
          if (a == null && b == null) {
            return left.supplierCode().compareTo(right.supplierCode());
          }
          if (a == null) {
            return 1;
          }
          if (b == null) {
            return -1;
          }
          int cmp = b.compareTo(a);
          return cmp != 0 ? cmp : left.supplierCode().compareTo(right.supplierCode());
        });
    return new AnalyticsViews.Scorecards(year, quarter, companyId, rows);
  }

  private static BigDecimal composite(BigDecimal performance, BigDecimal quality, BigDecimal delivery) {
    BigDecimal weighted = BigDecimal.ZERO;
    BigDecimal weights = BigDecimal.ZERO;
    if (performance != null) {
      weighted = weighted.add(performance.multiply(new BigDecimal("0.5")));
      weights = weights.add(new BigDecimal("0.5"));
    }
    if (quality != null) {
      weighted = weighted.add(quality.multiply(new BigDecimal("0.3")));
      weights = weights.add(new BigDecimal("0.3"));
    }
    if (delivery != null) {
      weighted = weighted.add(delivery.multiply(new BigDecimal("0.2")));
      weights = weights.add(new BigDecimal("0.2"));
    }
    return weights.signum() == 0
        ? null
        : weighted.divide(weights, 2, RoundingMode.HALF_UP);
  }

  private static String risk(BigDecimal composite) {
    if (composite == null) {
      return "UNKNOWN";
    }
    if (composite.compareTo(new BigDecimal("60")) < 0) {
      return "HIGH";
    }
    if (composite.compareTo(new BigDecimal("75")) < 0) {
      return "MEDIUM";
    }
    return "LOW";
  }

  private static BigDecimal money(BigDecimal value) {
    return value == null ? null : value.setScale(2, RoundingMode.HALF_UP);
  }

  private static String normalizeGrade(String grade) {
    if (grade == null || grade.isBlank()) {
      return null;
    }
    String value = grade.trim().toUpperCase();
    if (!GRADES.contains(value)) {
      throw new BizException(ErrorCode.BAD_REQUEST, "等级过滤只支持 A/B/C/D：" + grade);
    }
    return value;
  }

}
