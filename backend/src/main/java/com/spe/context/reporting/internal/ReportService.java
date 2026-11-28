package com.spe.context.reporting.internal;

import com.alibaba.excel.EasyExcel;
import com.spe.common.page.PageQuery;
import com.spe.common.page.PageResult;
import com.spe.common.web.BizException;
import com.spe.common.web.ErrorCode;
import com.spe.context.system.api.AuditAction;
import com.spe.context.system.api.AuditFacade;
import com.spe.context.system.api.AuditTargetType;
import com.spe.context.system.api.DataScope;
import com.spe.context.system.api.DataScopeFacade;
import com.spe.context.system.api.UserQueryFacade;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * 报表中心（docs/erp/39 §1）：查询键为代码内固定 SQL，不接受用户输入 SQL。
 * 每次运行保存 JSON 快照，CSV 从快照导出，保证同一运行结果可重复下载。
 */
@Service
@RequiredArgsConstructor
public class ReportService {

  private static final int SNAPSHOT_TTL_DAYS = 7;

  private final ReportDefinitionMapper definitionMapper;
  private final ReportRunMapper runMapper;
  private final ReportQueryRunner queryRunner;
  private final ObjectMapper objectMapper;
  private final AuditFacade auditFacade;
  private final DataScopeFacade dataScopeFacade;
  private final UserQueryFacade userQueryFacade;

  @Transactional(readOnly = true)
  public List<ReportDefinition> definitions() {
    return definitionMapper.findAll();
  }

  /**
   * 口径登记（BI-008）：指标定义/公式、数据范围、刷新频率、负责人四要素必须齐全。
   * 负责人必须是 ADMIN/MANAGER 在职用户；变更写 `REPORT_CALIBER_UPDATE` 审计并记录上次变更时间/人。
   */
  @Transactional
  public ReportDefinition updateCaliber(
      long definitionId,
      String caliber,
      String dataScopeNote,
      String refreshNote,
      long ownerId,
      long operatorId) {
    ReportDefinition definition =
        definitionMapper
            .findById(definitionId)
            .orElseThrow(() -> new BizException(ErrorCode.REPORT_DEFINITION_NOT_FOUND));
    if (caliber == null || caliber.isBlank()) {
      throw new BizException(ErrorCode.REPORT_CALIBER_INVALID, "指标定义/公式不能为空");
    }
    if (dataScopeNote == null || dataScopeNote.isBlank()) {
      throw new BizException(ErrorCode.REPORT_CALIBER_INVALID, "数据范围口径不能为空");
    }
    if (refreshNote == null || refreshNote.isBlank()) {
      throw new BizException(ErrorCode.REPORT_CALIBER_INVALID, "刷新频率口径不能为空");
    }
    com.spe.context.system.api.UserBrief owner =
        userQueryFacade
            .findById(ownerId)
            .orElseThrow(() -> new BizException(ErrorCode.REPORT_CALIBER_INVALID, "负责人不存在"));
    if (!owner.enabled()) {
      throw new BizException(ErrorCode.REPORT_CALIBER_INVALID, "负责人不在职");
    }
    if (owner.role() != com.spe.context.system.api.Role.ADMIN
        && owner.role() != com.spe.context.system.api.Role.MANAGER) {
      throw new BizException(ErrorCode.REPORT_CALIBER_INVALID, "负责人必须是 ADMIN 或 MANAGER");
    }
    LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
    if (definitionMapper.updateCaliber(
            definitionId,
            caliber.trim(),
            dataScopeNote.trim(),
            refreshNote.trim(),
            ownerId,
            operatorId,
            now)
        == 0) {
      throw new BizException(ErrorCode.REPORT_DEFINITION_NOT_FOUND);
    }
    auditFacade.record(
        AuditAction.REPORT_CALIBER_UPDATE,
        AuditTargetType.REPORT_DEFINITION,
        definitionId,
        Map.of(
            "code", definition.getCode(),
            "ownerId", ownerId,
            "previousOwnerId", definition.getOwnerId() == null ? "" : definition.getOwnerId(),
            "operatorId", operatorId));
    return definitionMapper.findById(definitionId).orElseThrow();
  }

  @Transactional
  public ReportRunView run(String code, long companyId, LocalDate asOf, long operatorId) {
    ensureCompany(companyId, operatorId);
    return runInternal(code, companyId, asOf, operatorId);
  }

  @Transactional
  public ReportRunView runInternal(
      String code, long companyId, LocalDate asOf, long operatorId) {
    ReportDefinition definition = requireActiveDefinition(code);
    // 审计摘要聚合的是 audit_log（没有 company_id），无法按公司收敛；
    // 只允许全部数据范围运行，避免 COMPANY 范围的 MANAGER 借任意 companyId 读到全库审计计数。
    if ("AUDIT_SUMMARY".equals(definition.getQueryKey())
        && !dataScopeFacade.scopeOf(operatorId).isAll()) {
      throw new BizException(ErrorCode.DATA_SCOPE_DENIED, "审计摘要仅限全部数据范围");
    }
    long started = System.nanoTime();
    List<Map<String, Object>> rows;
    try {
      rows = queryRunner.query(definition, companyId, asOf);
    } catch (RuntimeException ex) {
      ReportRun failed = new ReportRun();
      failed.setDefinitionId(definition.getId());
      failed.setCompanyId(companyId);
      failed.setAsOf(asOf);
      failed.setStatus("FAILED");
      failed.setRowCount(0);
      failed.setErrorMessage(truncate(ex.getMessage()));
      failed.setDurationMs((System.nanoTime() - started) / 1_000_000);
      failed.setRequestedBy(operatorId);
      failed.setAttempts(1);
      runMapper.insert(failed);
      throw ex;
    }
    long duration = (System.nanoTime() - started) / 1_000_000;
    ReportRun run = new ReportRun();
    run.setDefinitionId(definition.getId());
    run.setCompanyId(companyId);
    run.setAsOf(asOf);
    run.setStatus("SUCCESS");
    run.setRowCount(rows.size());
    try {
      run.setResultJson(objectMapper.writeValueAsString(rows));
    } catch (Exception ex) {
      throw new BizException(ErrorCode.REPORT_DEFINITION_NOT_FOUND, "报表序列化失败");
    }
    run.setDurationMs(duration);
    run.setRequestedBy(operatorId);
    run.setAttempts(1);
    run.setStartedAt(LocalDateTime.now(ZoneOffset.UTC));
    run.setExpiresAt(LocalDateTime.now(ZoneOffset.UTC).plusDays(SNAPSHOT_TTL_DAYS));
    runMapper.insert(run);
    auditFacade.record(
        AuditAction.REPORT_RUN,
        AuditTargetType.REPORT_RUN,
        run.getId(),
        Map.of("code", definition.getCode(), "companyId", companyId, "rows", rows.size()));
    return view(run, definition);
  }

  /** 异步运行：只入队 PENDING，由 worker 领取执行。 */
  @Transactional
  public ReportRunView requestAsync(
      String code, long companyId, LocalDate asOf, long operatorId) {
    ensureCompany(companyId, operatorId);
    return requestAsyncInternal(code, companyId, asOf, operatorId);
  }

  /** 周期调度的内部入口：由 worker 以系统身份调用，不再按创建人当前范围二次拦截。 */
  @Transactional
  ReportRunView requestAsyncInternal(
      String code, long companyId, LocalDate asOf, long operatorId) {
    ReportDefinition definition = requireActiveDefinition(code);
    ReportRun run = new ReportRun();
    run.setDefinitionId(definition.getId());
    run.setCompanyId(companyId);
    run.setAsOf(asOf);
    run.setStatus("PENDING");
    run.setRowCount(0);
    run.setDurationMs(0L);
    run.setRequestedBy(operatorId);
    run.setAttempts(0);
    runMapper.insert(run);
    auditFacade.record(
        AuditAction.REPORT_RUN,
        AuditTargetType.REPORT_RUN,
        run.getId(),
        Map.of("code", definition.getCode(), "companyId", companyId, "async", true));
    return view(run, definition);
  }

  @Transactional
  public ReportRunView retry(long runId, long operatorId) {
    ReportRun run =
        runMapper
            .findById(runId)
            .orElseThrow(() -> new BizException(ErrorCode.REPORT_RUN_NOT_FOUND));
    ensureCompany(run.getCompanyId(), operatorId);
    if (!"FAILED".equals(run.getStatus())) {
      throw new BizException(ErrorCode.REPORT_RUN_STATUS_INVALID, "仅失败的报表可重试");
    }
    if (runMapper.markPendingForRetry(runId) == 0) {
      throw new BizException(ErrorCode.REPORT_RUN_STATUS_INVALID);
    }
    auditFacade.record(
        AuditAction.REPORT_RUN_RETRY,
        AuditTargetType.REPORT_RUN,
        runId,
        Map.of("operatorId", operatorId));
    ReportDefinition definition =
        definitionMapper
            .findById(run.getDefinitionId())
            .orElseThrow(() -> new BizException(ErrorCode.REPORT_DEFINITION_NOT_FOUND));
    return view(runMapper.findById(runId).orElseThrow(), definition);
  }

  @Transactional(readOnly = true)
  public PageResult<ReportRunView> pageRuns(
      int page, int size, Long companyId, long operatorId) {
    DataScope scope = dataScopeFacade.scopeOf(operatorId);
    if (!scope.isAll() && companyId != null && !scope.allowsCompany(companyId)) {
      throw new BizException(ErrorCode.DATA_SCOPE_DENIED);
    }
    Long effectiveCompany = scope.enforceCompany(companyId);
    PageQuery query = PageQuery.of(page, size);
    return PageResult.of(
        runMapper.findPage(effectiveCompany, query.offset(), query.size()),
        runMapper.countBy(effectiveCompany),
        query.page(),
        query.size());
  }

  @Transactional(readOnly = true)
  public ReportRunView detail(long runId, long operatorId) {
    ReportRun run =
        runMapper
            .findById(runId)
            .orElseThrow(() -> new BizException(ErrorCode.REPORT_RUN_NOT_FOUND));
    ensureCompany(run.getCompanyId(), operatorId);
    ReportDefinition definition =
        definitionMapper
            .findById(run.getDefinitionId())
            .orElseThrow(() -> new BizException(ErrorCode.REPORT_DEFINITION_NOT_FOUND));
    return view(run, definition);
  }

  /** CSV 导出：与运行快照同口径，前置水印行（操作人/时间/报表/运行号），并记下载审计。 */
  @Transactional
  public Csv csv(long runId, long operatorId) {
    CsvSource source = source(runId, operatorId);
    StringBuilder csv = new StringBuilder();
    csv.append(escape(watermark(source.definition(), runId, operatorId, "csv"))).append("\n");
    csv.append(String.join(",", source.headers())).append("\n");
    for (Map<String, Object> row : source.rows()) {
      List<String> cells = new ArrayList<>();
      for (String header : source.headers()) {
        cells.add(escape(row.get(header)));
      }
      csv.append(String.join(",", cells)).append("\n");
    }
    auditDownload(source.definition(), runId, operatorId, "CSV");
    return new Csv(
        source.definition().getCode() + "-run" + runId + ".csv",
        csv.toString().getBytes(StandardCharsets.UTF_8));
  }

  /** Excel 导出：与 CSV 同一快照口径，表头取全部行字段的并集；首个数据行写水印并记审计。 */
  @Transactional
  public Excel excel(long runId, long operatorId) {
    CsvSource source = source(runId, operatorId);
    List<List<String>> head = source.headers().stream().map(List::of).toList();
    List<List<Object>> data = new ArrayList<>();
    data.add(List.of(watermark(source.definition(), runId, operatorId, "xlsx")));
    for (Map<String, Object> row : source.rows()) {
      data.add(source.headers().stream().map(row::get).toList());
    }
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    EasyExcel.write(out).head(head).sheet(source.definition().getCode()).doWrite(data);
    auditDownload(source.definition(), runId, operatorId, "XLSX");
    return new Excel(
        source.definition().getCode() + "-run" + runId + ".xlsx", out.toByteArray());
  }

  /**
   * 导出水印（BI-010）：告诉拿到文件的人「谁、何时、从哪次运行导出的」。
   * CSV 按单列首行写；XLSX 写入首个数据行首格——两者都不改动表头结构，解析器仍可跳过。
   */
  private static String watermark(
      ReportDefinition definition, long runId, long operatorId, String format) {
    return "导出自 SPE 报表中心 · "
        + definition.getCode()
        + " · run#"
        + runId
        + " · 操作人#"
        + operatorId
        + " · "
        + LocalDateTime.now(ZoneOffset.UTC)
        + " · "
        + format
        + " 水印，禁止外传";
  }

  private void auditDownload(
      ReportDefinition definition, long runId, long operatorId, String format) {
    auditFacade.record(
        AuditAction.REPORT_RUN_DOWNLOAD,
        AuditTargetType.REPORT_RUN,
        runId,
        Map.of("code", definition.getCode(), "format", format, "operatorId", operatorId));
  }

  private CsvSource source(long runId, long operatorId) {
    ReportRun run =
        runMapper
            .findById(runId)
            .orElseThrow(() -> new BizException(ErrorCode.REPORT_RUN_NOT_FOUND));
    ensureCompany(run.getCompanyId(), operatorId);
    if (!"SUCCESS".equals(run.getStatus())) {
      throw new BizException(ErrorCode.REPORT_RUN_STATUS_INVALID, "仅成功的报表可导出");
    }
    ReportDefinition definition =
        definitionMapper
            .findById(run.getDefinitionId())
            .orElseThrow(() -> new BizException(ErrorCode.REPORT_DEFINITION_NOT_FOUND));
    List<Map<String, Object>> rows;
    try {
      rows =
          run.getResultJson() == null
              ? List.of()
              : objectMapper.readValue(
                  run.getResultJson(), new TypeReference<List<Map<String, Object>>>() {});
    } catch (Exception ex) {
      throw new BizException(ErrorCode.REPORT_RUN_NOT_FOUND, "报表结果解析失败");
    }
    List<String> headers = new ArrayList<>();
    for (Map<String, Object> row : rows) {
      for (String key : row.keySet()) {
        if (!headers.contains(key)) {
          headers.add(key);
        }
      }
    }
    return new CsvSource(definition, rows, headers);
  }

  private record CsvSource(
      ReportDefinition definition, List<Map<String, Object>> rows, List<String> headers) {}

  private void ensureCompany(long companyId, long operatorId) {
    if (!dataScopeFacade.scopeOf(operatorId).allowsCompany(companyId)) {
      throw new BizException(ErrorCode.DATA_SCOPE_DENIED);
    }
  }

  private ReportDefinition requireActiveDefinition(String code) {
    return definitionMapper
        .findByCode(code == null ? null : code.trim().toUpperCase())
        .filter(value -> "ACTIVE".equals(value.getStatus()))
        .orElseThrow(() -> new BizException(ErrorCode.REPORT_DEFINITION_NOT_FOUND));
  }

  private ReportRunView view(ReportRun run, ReportDefinition definition) {
    return new ReportRunView(
        run.getId(),
        definition.getId(),
        definition.getCode(),
        definition.getName(),
        run.getCompanyId(),
        run.getAsOf(),
        run.getStatus(),
        run.getRowCount() == null ? 0 : run.getRowCount(),
        run.getDurationMs(),
        run.getAttempts() == null ? 0 : run.getAttempts(),
        run.getStartedAt(),
        run.getExpiresAt(),
        run.getCreatedAt());
  }

  static String escape(Object value) {
    if (value == null) {
      return "";
    }
    String text = value instanceof BigDecimal decimal ? decimal.toPlainString() : String.valueOf(value);
    // CSV 公式注入：Excel/Sheets 会把 = + - @ 开头的单元格当公式执行，前置单引号强制为文本。
    if (!text.isEmpty() && "=+-@\t\r".indexOf(text.charAt(0)) >= 0) {
      text = "'" + text;
    }
    if (text.contains(",") || text.contains("\"") || text.contains("\n")) {
      return "\"" + text.replace("\"", "\"\"") + "\"";
    }
    return text;
  }

  private static String truncate(String value) {
    if (value == null) {
      return null;
    }
    return value.length() <= 500 ? value : value.substring(0, 500);
  }

  /** CSV 下载结果。 */
  public record Csv(String filename, byte[] content) {}

  public record Excel(String filename, byte[] content) {}
}
