package com.spe.context.finance.internal;

import com.alibaba.excel.EasyExcel;
import com.spe.common.page.PageQuery;
import com.spe.common.page.PageResult;
import com.spe.common.web.BizException;
import com.spe.common.web.ErrorCode;
import com.spe.context.asset.api.AssetQueryFacade;
import com.spe.context.asset.api.AssetSubledgerSummary;
import com.spe.context.inventory.api.InventoryStockValuation;
import com.spe.context.inventory.api.InventoryValuationFacade;
import com.spe.context.procurement.api.ApSubledgerSummary;
import com.spe.context.procurement.api.ProcurementApQueryFacade;
import com.spe.context.sales.api.ArSubledgerSummary;
import com.spe.context.sales.api.SalesArQueryFacade;
import com.spe.context.masterdata.api.AccountMappingBrief;
import com.spe.context.masterdata.api.AccountType;
import com.spe.context.masterdata.api.GlAccountBrief;
import com.spe.context.masterdata.api.MasterDataQueryFacade;
import com.spe.context.system.api.DataScope;
import com.spe.context.system.api.DataScopeFacade;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 财务查询与报告（W5）：凭证、试算平衡、AP 子账对账。 */
@Service
@RequiredArgsConstructor
public class FinanceReportService {

  private final JournalEntryMapper entryMapper;
  private final JournalLineMapper lineMapper;
  private final FinancePresenter presenter;
  private final MasterDataQueryFacade masterDataQueryFacade;
  private final ProcurementApQueryFacade procurementApQueryFacade;
  private final SalesArQueryFacade salesArQueryFacade;
  private final AssetQueryFacade assetQueryFacade;
  private final InventoryValuationFacade inventoryValuationFacade;
  private final DataScopeFacade dataScopeFacade;

  @Transactional(readOnly = true)
  public PageResult<JournalEntrySummaryView> page(
      int page,
      int size,
      Long companyId,
      String sourceType,
      String keyword,
      LocalDate from,
      LocalDate to,
      long operatorId) {
    DataScope scope = dataScopeFacade.scopeOf(operatorId);
    if (!scope.isAll() && companyId != null && !scope.allowsCompany(companyId)) {
      throw new BizException(ErrorCode.DATA_SCOPE_DENIED);
    }
    Long effectiveCompany = scope.enforceCompany(companyId);
    PageQuery query = PageQuery.of(page, size);
    String like = FinanceSupport.keyword(keyword);
    String source = sourceType == null || sourceType.isBlank() ? null : sourceType.trim().toUpperCase();
    List<JournalEntry> rows =
        entryMapper.findPage(effectiveCompany, source, like, from, to, query.offset(), query.size());
    return PageResult.of(
        presenter.entries(rows),
        entryMapper.countBy(effectiveCompany, source, like, from, to),
        query.page(),
        query.size());
  }

  @Transactional(readOnly = true)
  public JournalEntryView detail(long id, long operatorId) {
    JournalEntry entry =
        entryMapper
            .findById(id)
            .orElseThrow(() -> new BizException(ErrorCode.JOURNAL_ENTRY_NOT_FOUND));
    ensureCompany(entry.getCompanyId(), operatorId);
    return presenter.entry(entry);
  }

  @Transactional(readOnly = true)
  public TrialBalanceView trialBalance(
      long companyId, LocalDate from, LocalDate to, long operatorId) {
    ensureCompany(companyId, operatorId);
    return presenter.trialBalance(
        companyId, from, to, lineMapper.totals(companyId, from, to, null));
  }

  /**
   * 资产负债表（FIN-014）：截至 asOf 的科目余额，按类型分组。
   *
   * <p>资产按借方净额、负债/权益按贷方净额；未结转损益 = 收入 - 费用（期间关账不生成结转
   * 凭证，故累计损益单独列示）。仅一次聚合查询 + 一次科目批量查询。
   */
  @Transactional(readOnly = true)
  public BalanceSheetView balanceSheet(long companyId, LocalDate asOf, long operatorId) {
    ensureCompany(companyId, operatorId);
    LocalDate effectiveDate = asOf == null ? LocalDate.now() : asOf;
    masterDataQueryFacade
        .findCompany(companyId)
        .orElseThrow(() -> new BizException(ErrorCode.COMPANY_NOT_FOUND));
    List<JournalLineMapper.AccountTotals> totals =
        lineMapper.totals(companyId, null, effectiveDate, null);
    Map<Long, GlAccountBrief> accounts = accountsOf(totals);

    List<BalanceSheetLineView> assets = new ArrayList<>();
    List<BalanceSheetLineView> liabilities = new ArrayList<>();
    List<BalanceSheetLineView> equity = new ArrayList<>();
    BigDecimal totalAssets = BigDecimal.ZERO;
    BigDecimal totalLiabilities = BigDecimal.ZERO;
    BigDecimal equityAccountTotal = BigDecimal.ZERO;
    BigDecimal revenue = BigDecimal.ZERO;
    BigDecimal expense = BigDecimal.ZERO;
    for (JournalLineMapper.AccountTotals total : totals) {
      GlAccountBrief account = accounts.get(total.accountId());
      if (account == null || account.accountType() == null) {
        continue;
      }
      switch (account.accountType()) {
        case ASSET -> {
          BigDecimal amount = total.debitTotal().subtract(total.creditTotal());
          if (amount.signum() != 0) {
            assets.add(line(total.accountId(), account, amount));
            totalAssets = totalAssets.add(amount);
          }
        }
        case LIABILITY -> {
          BigDecimal amount = total.creditTotal().subtract(total.debitTotal());
          if (amount.signum() != 0) {
            liabilities.add(line(total.accountId(), account, amount));
            totalLiabilities = totalLiabilities.add(amount);
          }
        }
        case EQUITY -> {
          BigDecimal amount = total.creditTotal().subtract(total.debitTotal());
          if (amount.signum() != 0) {
            equity.add(line(total.accountId(), account, amount));
            equityAccountTotal = equityAccountTotal.add(amount);
          }
        }
        case REVENUE -> revenue = revenue.add(total.creditTotal().subtract(total.debitTotal()));
        case EXPENSE -> expense = expense.add(total.debitTotal().subtract(total.creditTotal()));
      }
    }
    sortBalanceLines(assets);
    sortBalanceLines(liabilities);
    sortBalanceLines(equity);
    BigDecimal unclosedProfit = revenue.subtract(expense);
    BigDecimal totalEquity = equityAccountTotal.add(unclosedProfit);
    return new BalanceSheetView(
        companyId,
        effectiveDate,
        assets,
        liabilities,
        equity,
        totalAssets,
        totalLiabilities,
        equityAccountTotal,
        unclosedProfit,
        totalEquity,
        totalAssets.compareTo(totalLiabilities.add(totalEquity)) == 0);
  }

  /**
   * 利润表（FIN-014）：期间内收入与费用发生额。
   *
   * <p>收入按贷方净额、费用按借方净额；from/to 为空表示不限期间。仅一次聚合查询。
   */
  @Transactional(readOnly = true)
  public IncomeStatementView incomeStatement(
      long companyId, LocalDate from, LocalDate to, long operatorId) {
    ensureCompany(companyId, operatorId);
    masterDataQueryFacade
        .findCompany(companyId)
        .orElseThrow(() -> new BizException(ErrorCode.COMPANY_NOT_FOUND));
    List<JournalLineMapper.AccountTotals> totals =
        lineMapper.totals(companyId, from, to, null);
    Map<Long, GlAccountBrief> accounts = accountsOf(totals);
    List<IncomeStatementLineView> revenueLines = new ArrayList<>();
    List<IncomeStatementLineView> expenseLines = new ArrayList<>();
    BigDecimal totalRevenue = BigDecimal.ZERO;
    BigDecimal totalExpense = BigDecimal.ZERO;
    for (JournalLineMapper.AccountTotals total : totals) {
      GlAccountBrief account = accounts.get(total.accountId());
      if (account == null || account.accountType() == null) {
        continue;
      }
      if (account.accountType() == AccountType.REVENUE) {
        BigDecimal amount = total.creditTotal().subtract(total.debitTotal());
        if (amount.signum() != 0) {
          revenueLines.add(incomeLine(total.accountId(), account, amount));
          totalRevenue = totalRevenue.add(amount);
        }
      } else if (account.accountType() == AccountType.EXPENSE) {
        BigDecimal amount = total.debitTotal().subtract(total.creditTotal());
        if (amount.signum() != 0) {
          expenseLines.add(incomeLine(total.accountId(), account, amount));
          totalExpense = totalExpense.add(amount);
        }
      }
    }
    sortIncomeLines(revenueLines);
    sortIncomeLines(expenseLines);
    return new IncomeStatementView(
        companyId,
        from,
        to,
        revenueLines,
        expenseLines,
        totalRevenue,
        totalExpense,
        totalRevenue.subtract(totalExpense));
  }

  /**
   * 现金流量表（直接法，FIN-014）：以收款/付款/处置映射的现金科目为口径，
   * 按凭证来源归入经营/投资/筹资；无法归类的现金分录单列 OTHER。
   *
   * <p>期初 = 期间开始前现金科目借净额；期末 = 期初 + 期间净变动，恒等成立。
   */
  @Transactional(readOnly = true)
  public CashFlowView cashFlow(long companyId, LocalDate from, LocalDate to, long operatorId) {
    ensureCompany(companyId, operatorId);
    masterDataQueryFacade
        .findCompany(companyId)
        .orElseThrow(() -> new BizException(ErrorCode.COMPANY_NOT_FOUND));
    LocalDate effectiveTo = to == null ? LocalDate.now() : to;
    if (from != null && from.isAfter(effectiveTo)) {
      throw new BizException(ErrorCode.BAD_REQUEST, "期间开始不能晚于结束");
    }
    AccountMappingBrief receipt =
        masterDataQueryFacade
            .findEffectiveAccountMapping(
                companyId, JournalPostingService.SOURCE_CUSTOMER_RECEIPT, effectiveTo)
            .orElseThrow(() -> new BizException(ErrorCode.ACCOUNT_MAPPING_MISSING, "未配置收款科目映射"));
    AccountMappingBrief payment =
        masterDataQueryFacade
            .findEffectiveAccountMapping(companyId, JournalPostingService.SOURCE_PAYMENT, effectiveTo)
            .orElseThrow(() -> new BizException(ErrorCode.ACCOUNT_MAPPING_MISSING, "未配置付款科目映射"));
    LinkedHashSet<Long> cashAccounts = new LinkedHashSet<>();
    cashAccounts.add(receipt.debitAccountId());
    cashAccounts.add(payment.creditAccountId());
    masterDataQueryFacade
        .findEffectiveAccountMapping(
            companyId, JournalPostingService.SOURCE_ASSET_DISPOSAL, effectiveTo)
        .ifPresent(mapping -> cashAccounts.add(mapping.debitAccountId()));
    cashAccounts.removeIf(accountId -> accountId == null || accountId <= 0);
    if (cashAccounts.isEmpty()) {
      throw new BizException(ErrorCode.ACCOUNT_MAPPING_MISSING, "未配置现金/银行科目映射");
    }
    BigDecimal opening =
        from == null
            ? BigDecimal.ZERO
            : lineMapper.cashBalanceBefore(companyId, cashAccounts, from);
    BigDecimal operatingIn = BigDecimal.ZERO;
    BigDecimal operatingOut = BigDecimal.ZERO;
    BigDecimal investingIn = BigDecimal.ZERO;
    BigDecimal investingOut = BigDecimal.ZERO;
    BigDecimal financingIn = BigDecimal.ZERO;
    BigDecimal financingOut = BigDecimal.ZERO;
    BigDecimal otherNet = BigDecimal.ZERO;
    BigDecimal netChange = BigDecimal.ZERO;
    List<CashFlowView.Row> rows = new ArrayList<>();
    for (JournalLineMapper.CashMovement movement :
        lineMapper.cashMovements(companyId, cashAccounts, from, effectiveTo)) {
      BigDecimal inflow = FinanceSupport.money(movement.debitTotal());
      BigDecimal outflow = FinanceSupport.money(movement.creditTotal());
      if (inflow.signum() == 0 && outflow.signum() == 0) {
        continue;
      }
      String category = cashFlowCategory(movement.sourceType());
      switch (category) {
        case "OPERATING" -> {
          operatingIn = operatingIn.add(inflow);
          operatingOut = operatingOut.add(outflow);
        }
        case "INVESTING" -> {
          investingIn = investingIn.add(inflow);
          investingOut = investingOut.add(outflow);
        }
        case "FINANCING" -> {
          financingIn = financingIn.add(inflow);
          financingOut = financingOut.add(outflow);
        }
        default -> otherNet = otherNet.add(inflow.subtract(outflow));
      }
      netChange = netChange.add(inflow.subtract(outflow));
      rows.add(
          new CashFlowView.Row(
              movement.sourceType(), category, inflow, outflow, inflow.subtract(outflow)));
    }
    rows.sort(
        Comparator.comparingInt((CashFlowView.Row row) -> cashFlowRank(row.category()))
            .thenComparing(row -> row.sourceType() == null ? "" : row.sourceType()));
    BigDecimal closing = opening.add(netChange);
    return new CashFlowView(
        companyId,
        from,
        effectiveTo,
        opening,
        operatingIn,
        operatingOut,
        operatingIn.subtract(operatingOut),
        investingIn,
        investingOut,
        investingIn.subtract(investingOut),
        financingIn,
        financingOut,
        financingIn.subtract(financingOut),
        otherNet,
        netChange,
        closing,
        closing.compareTo(opening.add(netChange)) == 0,
        rows);
  }

  private static String cashFlowCategory(String sourceType) {
    if (sourceType == null) {
      return "OTHER";
    }
    return switch (sourceType) {
      case JournalPostingService.SOURCE_CUSTOMER_RECEIPT,
              JournalPostingService.SOURCE_PAYMENT,
              JournalPostingService.SOURCE_EXPENSE_CLAIM ->
          "OPERATING";
      case JournalPostingService.SOURCE_ASSET_DISPOSAL,
              JournalPostingService.SOURCE_ASSET_CAPITALIZATION ->
          "INVESTING";
      default -> "OTHER";
    };
  }

  private static int cashFlowRank(String category) {
    return switch (category) {
      case "OPERATING" -> 0;
      case "INVESTING" -> 1;
      case "FINANCING" -> 2;
      default -> 3;
    };
  }

  /** 现金流量表 Excel：与 JSON 同口径，含期初/期末与分类小计。 */
  @Transactional(readOnly = true)
  public StatementExcel cashFlowExcel(long companyId, LocalDate from, LocalDate to, long operatorId) {
    CashFlowView flow = cashFlow(companyId, from, to, operatorId);
    List<List<String>> head =
        List.of(
            List.of("类别"), List.of("来源"), List.of("流入"), List.of("流出"), List.of("净额"));
    List<List<Object>> rows = new ArrayList<>();
    rows.add(List.of("期初", "期初现金余额", "", "", flow.openingBalance()));
    for (CashFlowView.Row row : flow.rows()) {
      rows.add(List.of(row.category(), row.sourceType(), row.inflow(), row.outflow(), row.net()));
    }
    rows.add(
        List.of(
            "小计",
            "经营净额",
            flow.operatingInflow(),
            flow.operatingOutflow(),
            flow.operatingNet()));
    rows.add(
        List.of(
            "小计",
            "投资净额",
            flow.investingInflow(),
            flow.investingOutflow(),
            flow.investingNet()));
    rows.add(
        List.of(
            "小计",
            "筹资净额",
            flow.financingInflow(),
            flow.financingOutflow(),
            flow.financingNet()));
    rows.add(List.of("小计", "其他净额", "", "", flow.otherNet()));
    rows.add(List.of("期末", "期末现金余额", "", "", flow.closingBalance()));
    String suffix =
        (flow.from() == null ? "all" : flow.from().toString()) + "-" + flow.to();
    return new StatementExcel(
        "cash-flow-" + suffix + ".xlsx", writeExcel("现金流量表", head, rows));
  }

  /** 资产负债表 Excel：与 JSON 同口径，含合计与平衡校验行。 */
  @Transactional(readOnly = true)
  public StatementExcel balanceSheetExcel(long companyId, LocalDate asOf, long operatorId) {
    BalanceSheetView sheet = balanceSheet(companyId, asOf, operatorId);
    List<List<String>> head = statementHead();
    List<List<Object>> rows = new ArrayList<>();
    addBalanceRows(rows, "资产", sheet.assets());
    addBalanceRows(rows, "负债", sheet.liabilities());
    addBalanceRows(rows, "权益", sheet.equity());
    rows.add(List.of("权益", "", "未结转损益（累计）", sheet.unclosedProfit()));
    rows.add(List.of("资产", "", "资产合计", sheet.totalAssets()));
    rows.add(List.of("负债", "", "负债合计", sheet.totalLiabilities()));
    rows.add(List.of("权益", "", "权益合计（含未结转损益）", sheet.totalEquity()));
    rows.add(List.of("校验", "", sheet.balanced() ? "平衡" : "不平衡", ""));
    return new StatementExcel(
        "balance-sheet-" + sheet.asOf() + ".xlsx", writeExcel("资产负债表", head, rows));
  }

  /** 利润表 Excel：与 JSON 同口径，含收入/费用明细与净利润。 */
  @Transactional(readOnly = true)
  public StatementExcel incomeStatementExcel(
      long companyId, LocalDate from, LocalDate to, long operatorId) {
    IncomeStatementView statement = incomeStatement(companyId, from, to, operatorId);
    List<List<String>> head = statementHead();
    List<List<Object>> rows = new ArrayList<>();
    for (IncomeStatementLineView line : statement.revenue()) {
      rows.add(List.of("收入", line.accountCode(), line.accountName(), line.amount()));
    }
    for (IncomeStatementLineView line : statement.expenses()) {
      rows.add(List.of("费用", line.accountCode(), line.accountName(), line.amount()));
    }
    rows.add(List.of("收入", "", "收入合计", statement.totalRevenue()));
    rows.add(List.of("费用", "", "费用合计", statement.totalExpense()));
    rows.add(List.of("净利润", "", "净利润", statement.netProfit()));
    String suffix =
        (statement.from() == null ? "all" : statement.from().toString())
            + "-"
            + (statement.to() == null ? "all" : statement.to().toString());
    return new StatementExcel(
        "income-statement-" + suffix + ".xlsx", writeExcel("利润表", head, rows));
  }

  private static List<List<String>> statementHead() {
    return List.of(List.of("类别"), List.of("科目编码"), List.of("科目名称"), List.of("金额"));
  }

  private static void addBalanceRows(
      List<List<Object>> rows, String category, List<BalanceSheetLineView> lines) {
    for (BalanceSheetLineView line : lines) {
      rows.add(List.of(category, line.accountCode(), line.accountName(), line.amount()));
    }
  }

  private static byte[] writeExcel(
      String sheetName, List<List<String>> head, List<List<Object>> rows) {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    EasyExcel.write(out).head(head).sheet(sheetName).doWrite(rows);
    return out.toByteArray();
  }

  private void ensureCompany(long companyId, long operatorId) {
    if (!dataScopeFacade.scopeOf(operatorId).allowsCompany(companyId)) {
      throw new BizException(ErrorCode.DATA_SCOPE_DENIED);
    }
  }

  private Map<Long, GlAccountBrief> accountsOf(List<JournalLineMapper.AccountTotals> totals) {
    return masterDataQueryFacade.findAccounts(
            totals.stream().map(JournalLineMapper.AccountTotals::accountId).toList())
        .stream()
        .collect(Collectors.toMap(GlAccountBrief::id, Function.identity()));
  }

  private static BalanceSheetLineView line(
      long accountId, GlAccountBrief account, BigDecimal amount) {
    return new BalanceSheetLineView(accountId, account.code(), account.name(), amount);
  }

  private static IncomeStatementLineView incomeLine(
      long accountId, GlAccountBrief account, BigDecimal amount) {
    return new IncomeStatementLineView(accountId, account.code(), account.name(), amount);
  }

  private static void sortBalanceLines(List<BalanceSheetLineView> lines) {
    lines.sort(
        Comparator.comparing(
                (BalanceSheetLineView line) -> line.accountCode() == null ? "" : line.accountCode())
            .thenComparing(line -> line.accountName() == null ? "" : line.accountName()));
  }

  private static void sortIncomeLines(List<IncomeStatementLineView> lines) {
    lines.sort(
        Comparator.comparing(
                (IncomeStatementLineView line) ->
                    line.accountCode() == null ? "" : line.accountCode())
            .thenComparing(line -> line.accountName() == null ? "" : line.accountName()));
  }

  /**
   * AP 子账 vs GL：子账 = 已批准发票 - 已付；GL = 应付科目贷方 - 借方（截至 asOf）。
   *
   * <p>调用方必须在同一公司内配置 `SUPPLIER_INVOICE` 与 `PAYMENT` 的映射，否则 2402。
   */
  @Transactional(readOnly = true)
  public ApReconciliationView apReconciliation(
      long companyId, LocalDate asOf, long operatorId) {
    ensureCompany(companyId, operatorId);
    LocalDate effectiveDate = asOf == null ? LocalDate.now() : asOf;
    AccountMappingBrief invoiceMapping =
        masterDataQueryFacade
            .findEffectiveAccountMapping(companyId, JournalPostingService.SOURCE_SUPPLIER_INVOICE, effectiveDate)
            .orElseThrow(() -> new BizException(ErrorCode.ACCOUNT_MAPPING_MISSING, "未配置发票科目映射"));
    AccountMappingBrief paymentMapping =
        masterDataQueryFacade
            .findEffectiveAccountMapping(companyId, JournalPostingService.SOURCE_PAYMENT, effectiveDate)
            .orElseThrow(() -> new BizException(ErrorCode.ACCOUNT_MAPPING_MISSING, "未配置付款科目映射"));
    Set<Long> apAccounts =
        new java.util.LinkedHashSet<>(
            List.of(invoiceMapping.creditAccountId(), paymentMapping.debitAccountId()));
    List<JournalLineMapper.AccountTotals> totals =
        lineMapper.totals(companyId, null, effectiveDate, apAccounts);
    BigDecimal glBalance =
        totals.stream()
            .map(total -> total.creditTotal().subtract(total.debitTotal()))
            .reduce(BigDecimal.ZERO, BigDecimal::add);
    ApSubledgerSummary subledger = procurementApQueryFacade.summarise(companyId, effectiveDate);
    BigDecimal difference = subledger.balance().subtract(glBalance);
    return new ApReconciliationView(
        companyId,
        effectiveDate,
        subledger.invoicedTotal(),
        subledger.paidTotal(),
        subledger.returnedTotal(),
        subledger.balance(),
        glBalance,
        difference,
        difference.signum() == 0);
  }

  /**
   * AR 子账 vs GL（docs/erp/34 FIN-004）。子账 = 已开票 - 已收款 - 已贷项；GL 取开票借方、
   * 收款与退货贷项涉及的应收科目截至 asOf 的借方 - 贷方。差异不抛异常，如实呈现。
   */
  @Transactional(readOnly = true)
  public ArReconciliationView arReconciliation(
      long companyId, LocalDate asOf, long operatorId) {
    ensureCompany(companyId, operatorId);
    LocalDate effectiveDate = asOf == null ? LocalDate.now() : asOf;
    AccountMappingBrief invoiceMapping =
        masterDataQueryFacade
            .findEffectiveAccountMapping(companyId, JournalPostingService.SOURCE_SALES_INVOICE, effectiveDate)
            .orElseThrow(() -> new BizException(ErrorCode.ACCOUNT_MAPPING_MISSING, "未配置销售发票科目映射"));
    AccountMappingBrief receiptMapping =
        masterDataQueryFacade
            .findEffectiveAccountMapping(companyId, JournalPostingService.SOURCE_CUSTOMER_RECEIPT, effectiveDate)
            .orElseThrow(() -> new BizException(ErrorCode.ACCOUNT_MAPPING_MISSING, "未配置客户收款科目映射"));
    Set<Long> arAccounts =
        new LinkedHashSet<>(
            List.of(invoiceMapping.debitAccountId(), receiptMapping.creditAccountId()));
    masterDataQueryFacade
        .findEffectiveAccountMapping(companyId, JournalPostingService.SOURCE_SALES_RETURN, effectiveDate)
        .ifPresent(mapping -> arAccounts.add(mapping.creditAccountId()));
    List<JournalLineMapper.AccountTotals> totals =
        lineMapper.totals(companyId, null, effectiveDate, arAccounts);
    BigDecimal glBalance =
        totals.stream()
            .map(total -> total.debitTotal().subtract(total.creditTotal()))
            .reduce(BigDecimal.ZERO, BigDecimal::add);
    ArSubledgerSummary subledger = salesArQueryFacade.summarise(companyId, effectiveDate);
    BigDecimal difference = subledger.balance().subtract(glBalance);
    return new ArReconciliationView(
        companyId,
        effectiveDate,
        subledger.invoicedTotal(),
        subledger.receivedTotal(),
        subledger.returnedTotal(),
        subledger.balance(),
        glBalance,
        difference,
        difference.signum() == 0);
  }

  /**
   * 固定资产子账 vs GL（docs/erp/38 PAH-005）：子账取 ACTIVE 资产的原值/累计折旧/净值；GL 取
   * `ASSET_CAPITALIZATION.debit` 的借方净额与 `ASSET_DEPRECIATION.credit` 的贷方净额（未配置
   * 折旧映射视为 0）。处置同时冲减原值与累计折旧，净值从子账移除，两边口径一致。
   */
  @Transactional(readOnly = true)
  public AssetReconciliationView assetReconciliation(long companyId, long operatorId) {
    ensureCompany(companyId, operatorId);
    LocalDate today = LocalDate.now();
    AccountMappingBrief capitalization =
        masterDataQueryFacade
            .findEffectiveAccountMapping(
                companyId, JournalPostingService.SOURCE_ASSET_CAPITALIZATION, today)
            .orElseThrow(
                () -> new BizException(ErrorCode.ACCOUNT_MAPPING_MISSING, "未配置资产资本化科目映射"));
    BigDecimal glOriginal =
        lineMapper.totals(companyId, null, today, Set.of(capitalization.debitAccountId())).stream()
            .map(total -> total.debitTotal().subtract(total.creditTotal()))
            .reduce(BigDecimal.ZERO, BigDecimal::add);
    BigDecimal glAccumulated =
        masterDataQueryFacade
            .findEffectiveAccountMapping(companyId, JournalPostingService.SOURCE_ASSET_DEPRECIATION, today)
            .map(
                mapping ->
                    lineMapper.totals(companyId, null, today, Set.of(mapping.creditAccountId())).stream()
                        .map(total -> total.creditTotal().subtract(total.debitTotal()))
                        .reduce(BigDecimal.ZERO, BigDecimal::add))
            .orElse(BigDecimal.ZERO);
    AssetSubledgerSummary subledger = assetQueryFacade.summarise(companyId);
    BigDecimal glNet = glOriginal.subtract(glAccumulated);
    BigDecimal difference = subledger.netBookValue().subtract(glNet);
    return new AssetReconciliationView(
        companyId,
        subledger.originalCost(),
        subledger.accumulatedDepreciation(),
        subledger.netBookValue(),
        glOriginal,
        glAccumulated,
        glNet,
        difference,
        difference.signum() == 0);
  }

  /**
   * 库存子账 vs GL（docs/erp/54 §4.8）。子账取库存估值门面；GL 取库存类科目截至 asOf 的
   * 借方 - 贷方。差异不抛异常：可能是未过账的盘点调整，报表如实呈现。
   */
  @Transactional(readOnly = true)
  public InventoryReconciliationView inventoryReconciliation(
      long companyId, LocalDate asOf, long operatorId) {
    ensureCompany(companyId, operatorId);
    LocalDate effectiveDate = asOf == null ? LocalDate.now() : asOf;
    List<InventoryStockValuation> valuations = inventoryValuationFacade.valuations(companyId);
    BigDecimal subledgerValue =
        valuations.stream()
            .map(InventoryStockValuation::value)
            .reduce(BigDecimal.ZERO, BigDecimal::add);
    Set<Long> inventoryAccounts = new LinkedHashSet<>();
    addAccount(inventoryAccounts, companyId, "GOODS_RECEIPT", effectiveDate, true);
    addAccount(inventoryAccounts, companyId, "PURCHASE_RETURN_INVOICED", effectiveDate, false);
    addAccount(inventoryAccounts, companyId, "PURCHASE_RETURN_UNINVOICED", effectiveDate, false);
    addAccount(inventoryAccounts, companyId, "INVENTORY_ISSUE", effectiveDate, false);
    addAccount(inventoryAccounts, companyId, "INVENTORY_ADJUSTMENT_GAIN", effectiveDate, true);
    addAccount(inventoryAccounts, companyId, "INVENTORY_ADJUSTMENT_LOSS", effectiveDate, false);
    // 销售发货贷记库存、销售退货成本借记库存；漏掉这两类会让 GL 与子账长期假差异。
    addAccount(inventoryAccounts, companyId, "SALES_SHIPMENT", effectiveDate, false);
    addAccount(inventoryAccounts, companyId, "SALES_RETURN_COST", effectiveDate, true);
    BigDecimal glValue =
        inventoryAccounts.isEmpty()
            ? BigDecimal.ZERO
            : lineMapper.totals(companyId, null, effectiveDate, inventoryAccounts).stream()
                .map(total -> total.debitTotal().subtract(total.creditTotal()))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    BigDecimal difference = subledgerValue.subtract(glValue);
    List<InventoryReconciliationRowView> rows =
        valuations.stream()
            .map(
                row ->
                    new InventoryReconciliationRowView(
                        row.warehouseId(),
                        row.itemId(),
                        row.lotId(),
                        row.valuationMethod(),
                        row.qty(),
                        row.value()))
            .toList();
    return new InventoryReconciliationView(
        companyId,
        effectiveDate,
        subledgerValue,
        glValue,
        difference,
        difference.signum() == 0,
        rows);
  }

  private void addAccount(
      Set<Long> target, long companyId, String eventType, LocalDate date, boolean inventoryIsDebit) {
    masterDataQueryFacade
        .findEffectiveAccountMapping(companyId, eventType, date)
        .ifPresent(
            mapping -> {
              Long accountId =
                  inventoryIsDebit ? mapping.debitAccountId() : mapping.creditAccountId();
              if (accountId != null && accountId > 0) {
                target.add(accountId);
              }
            });
  }
}
