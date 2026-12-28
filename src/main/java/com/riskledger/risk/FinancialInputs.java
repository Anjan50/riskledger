package com.riskledger.risk;

import java.math.BigDecimal;

/** What the score is computed from. A null means "not known", which is never treated as zero. */
public record FinancialInputs(
        BigDecimal revenue, BigDecimal priorRevenue, BigDecimal totalDebt, BigDecimal equity,
        BigDecimal operatingIncome, BigDecimal interestExpense, BigDecimal netIncome,
        BigDecimal currentAssets, BigDecimal currentLiabilities, BigDecimal onTimePaymentRate) {}
