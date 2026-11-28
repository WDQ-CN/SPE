package com.spe.context.sales.api;

import java.math.BigDecimal;

/** 按物料+月份汇总的实际发货数量（预测准确率回算用，只读）。 */
public record SalesShippedPeriod(long itemId, String period, BigDecimal qty) {}
