package com.spe.context.finance.internal;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * 资产负债表（docs/erp/34 FIN-014）。
 *
 * <p>资产 = 负债 + 所有者权益 + 未结转损益；未结转损益为收入减费用的累计余额，
 * 因为期间关账不生成结转凭证。资产与负债+权益相等时 {@code balanced=true}。
 */
public record BalanceSheetView(
    long companyId,
    LocalDate asOf,
    List<BalanceSheetLineView> assets,
    List<BalanceSheetLineView> liabilities,
    List<BalanceSheetLineView> equity,
    BigDecimal totalAssets,
    BigDecimal totalLiabilities,
    BigDecimal equityAccountTotal,
    BigDecimal unclosedProfit,
    BigDecimal totalEquity,
    boolean balanced) {}
