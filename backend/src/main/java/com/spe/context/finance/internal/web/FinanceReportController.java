package com.spe.context.finance.internal.web;

import com.spe.common.security.AuthenticatedOperator;
import com.spe.common.web.Result;
import com.spe.context.finance.internal.ApReconciliationView;
import com.spe.context.finance.internal.ArReconciliationView;
import com.spe.context.finance.internal.AssetReconciliationView;
import com.spe.context.finance.internal.BalanceSheetView;
import com.spe.context.finance.internal.CashFlowView;
import com.spe.context.finance.internal.FinanceReportService;
import com.spe.context.finance.internal.IncomeStatementView;
import com.spe.context.finance.internal.InventoryReconciliationView;
import com.spe.context.finance.internal.StatementExcel;
import com.spe.context.finance.internal.TrialBalanceView;
import java.time.LocalDate;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 财务报表（W5/FIN-014）：试算平衡、资产负债表、利润表与 AP/AR/资产/库存子账对账（docs/erp/34/38）。 */
@RestController
@RequestMapping("/api/finance/reports")
@PreAuthorize("hasAnyRole('ADMIN','MANAGER')")
@RequiredArgsConstructor
public class FinanceReportController {

  private final FinanceReportService reportService;

  @GetMapping("/trial-balance")
  public Result<TrialBalanceView> trialBalance(
      @RequestParam long companyId,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
      @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(reportService.trialBalance(companyId, from, to, operator.uid()));
  }

  @GetMapping("/balance-sheet")
  public Result<BalanceSheetView> balanceSheet(
      @RequestParam long companyId,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf,
      @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(reportService.balanceSheet(companyId, asOf, operator.uid()));
  }

  @GetMapping("/income-statement")
  public Result<IncomeStatementView> incomeStatement(
      @RequestParam long companyId,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
      @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(reportService.incomeStatement(companyId, from, to, operator.uid()));
  }

  @GetMapping("/cash-flow")
  public Result<CashFlowView> cashFlow(
      @RequestParam long companyId,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
      @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(reportService.cashFlow(companyId, from, to, operator.uid()));
  }

  @GetMapping("/cash-flow/export.xlsx")
  public ResponseEntity<byte[]> cashFlowExcel(
      @RequestParam long companyId,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
      @AuthenticationPrincipal AuthenticatedOperator operator) {
    StatementExcel excel = reportService.cashFlowExcel(companyId, from, to, operator.uid());
    return excelResponse(excel);
  }

  @GetMapping("/balance-sheet/export.xlsx")
  public ResponseEntity<byte[]> balanceSheetExcel(
      @RequestParam long companyId,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf,
      @AuthenticationPrincipal AuthenticatedOperator operator) {
    StatementExcel excel = reportService.balanceSheetExcel(companyId, asOf, operator.uid());
    return excelResponse(excel);
  }

  @GetMapping("/income-statement/export.xlsx")
  public ResponseEntity<byte[]> incomeStatementExcel(
      @RequestParam long companyId,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
      @AuthenticationPrincipal AuthenticatedOperator operator) {
    StatementExcel excel = reportService.incomeStatementExcel(companyId, from, to, operator.uid());
    return excelResponse(excel);
  }

  @GetMapping("/ap-reconciliation")
  public Result<ApReconciliationView> apReconciliation(
      @RequestParam long companyId,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf,
      @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(reportService.apReconciliation(companyId, asOf, operator.uid()));
  }

  @GetMapping("/ar-reconciliation")
  public Result<ArReconciliationView> arReconciliation(
      @RequestParam long companyId,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf,
      @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(reportService.arReconciliation(companyId, asOf, operator.uid()));
  }

  @GetMapping("/asset-reconciliation")
  public Result<AssetReconciliationView> assetReconciliation(
      @RequestParam long companyId,
      @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(reportService.assetReconciliation(companyId, operator.uid()));
  }

  @GetMapping("/inventory-reconciliation")
  public Result<InventoryReconciliationView> inventoryReconciliation(
      @RequestParam long companyId,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf,
      @AuthenticationPrincipal AuthenticatedOperator operator) {
    return Result.ok(reportService.inventoryReconciliation(companyId, asOf, operator.uid()));
  }

  private static ResponseEntity<byte[]> excelResponse(StatementExcel excel) {
    return ResponseEntity.ok()
        .header(
            HttpHeaders.CONTENT_DISPOSITION,
            ContentDisposition.attachment().filename(excel.filename()).build().toString())
        .contentType(
            MediaType.parseMediaType(
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
        .body(excel.content());
  }
}
