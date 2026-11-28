package com.spe.context.finance.internal;

import java.math.BigDecimal;

/** 手工凭证行命令。 */
public record ManualJournalLineCommand(
    long accountId, BigDecimal debit, BigDecimal credit, String description) {}
