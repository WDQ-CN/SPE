package com.spe.context.finance.internal;

/** 财务报表 Excel 导出结果（docs/erp/34 FIN-014）。 */
public record StatementExcel(String filename, byte[] content) {}
