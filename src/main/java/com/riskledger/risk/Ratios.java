package com.riskledger.risk;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Ratios are null when an input is missing or the ratio has no meaning (for example debt / negative income). */
public record Ratios(
        BigDecimal debtToRevenue, BigDecimal debtToEquity, BigDecimal debtToIncome, BigDecimal interestCoverage,
        BigDecimal netMargin, BigDecimal currentRatio, BigDecimal revenueGrowth, BigDecimal onTimePaymentRate) {

    public static Ratios from(FinancialInputs in) {
        BigDecimal growth = positiveRatio(in.revenue(), in.priorRevenue());
        return new Ratios(
                positiveRatio(in.totalDebt(), in.revenue()),
                positiveRatio(in.totalDebt(), in.equity()),
                positiveRatio(in.totalDebt(), in.netIncome()),
                positiveRatio(in.operatingIncome(), in.interestExpense()),
                positiveRatio(in.netIncome(), in.revenue()),
                positiveRatio(in.currentAssets(), in.currentLiabilities()),
                growth == null ? null : growth.subtract(BigDecimal.ONE),
                in.onTimePaymentRate());
    }

    private static BigDecimal positiveRatio(BigDecimal numerator, BigDecimal denominator) {
        if (numerator == null || denominator == null || denominator.signum() <= 0) {
            return null;
        }
        return numerator.divide(denominator, 4, RoundingMode.HALF_UP);
    }
}
