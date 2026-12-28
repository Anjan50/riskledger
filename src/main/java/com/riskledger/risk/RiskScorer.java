package com.riskledger.risk;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * Transparent, rule-based score for demonstration. It is not a credit rating.
 *
 * <p>Each ratio maps to a 0-100 risk through a piecewise-linear curve, so a tiny change in a ratio can never
 * cause a jump in the score. The score is the weighted average over the factors that are known.
 */
@Component
public class RiskScorer {
    public static final String MODEL_VERSION = "1.0";
    static final int MIN_COVERAGE = 70;

    private static final double[][] DEBT_TO_REVENUE = {{0, 0}, {0.3, 25}, {1, 65}, {2, 100}};
    private static final double[][] DEBT_TO_EQUITY = {{0, 0}, {1, 30}, {2, 60}, {4, 100}};
    private static final double[][] INTEREST_COVERAGE = {{1, 100}, {2, 75}, {4, 45}, {8, 15}, {15, 0}};
    private static final double[][] NET_MARGIN = {{-0.10, 100}, {0, 60}, {0.05, 35}, {0.15, 5}, {0.20, 0}};
    private static final double[][] CURRENT_RATIO = {{0.5, 100}, {1, 55}, {1.5, 20}, {2, 0}};
    private static final double[][] REVENUE_GROWTH = {{-0.20, 100}, {0, 45}, {0.10, 10}, {0.15, 0}};
    private static final double[][] ON_TIME_PAYMENTS = {{0.70, 100}, {0.90, 50}, {0.98, 10}, {1, 0}};

    private record Factor(String code, String label, BigDecimal value, int weight, Double risk, String note) {}

    public ScoreResult score(FinancialInputs in, Integer sic) {
        Ratios r = Ratios.from(in);
        List<Factor> factors = new ArrayList<>();
        factors.add(curve("DEBT_TO_REVENUE", "Debt to revenue", r.debtToRevenue(), 20, DEBT_TO_REVENUE));
        factors.add(debtToEquity(in, r));
        factors.add(interestCoverage(in, r));
        factors.add(curve("NET_MARGIN", "Net margin", r.netMargin(), 15, NET_MARGIN));
        factors.add(curve("CURRENT_RATIO", "Current ratio", r.currentRatio(), 10, CURRENT_RATIO));
        factors.add(curve("REVENUE_GROWTH", "Revenue growth", r.revenueGrowth(), 15, REVENUE_GROWTH));

        // The six factors above add up to 100. Payment history is private data that only a lender or supplier
        // holds, so it is an extra factor and its absence does not count against coverage.
        int coverage = factors.stream().filter(f -> f.risk() != null).mapToInt(Factor::weight).sum();
        if (r.onTimePaymentRate() != null) {
            factors.add(curve("PAYMENT_HISTORY", "On-time payments", r.onTimePaymentRate(), 20, ON_TIME_PAYMENTS));
        }

        if (sic != null && sic >= 6000 && sic <= 6799) {
            return unscored(AssessmentStatus.UNSUPPORTED_SECTOR, coverage, r, factors,
                    "Banks, insurers and real-estate vehicles fund themselves with debt by design, "
                            + "so these leverage rules would be misleading.");
        }
        if (in.totalDebt() == null) {
            return unscored(AssessmentStatus.INSUFFICIENT_DATA, coverage, r, factors,
                    "Total debt is not known, so no score is given.");
        }
        if (coverage < MIN_COVERAGE) {
            return unscored(AssessmentStatus.INSUFFICIENT_DATA, coverage, r, factors,
                    "Only " + coverage + "% of the scoring inputs are known; " + MIN_COVERAGE + "% is required.");
        }

        int known = factors.stream().filter(f -> f.risk() != null).mapToInt(Factor::weight).sum();
        double total = 0;
        for (Factor f : factors) {
            total += f.risk() == null ? 0 : f.risk() * f.weight() / known;
        }
        int score = (int) Math.round(total);
        List<String> notes = coverage < 100
                ? List.of("Unavailable factors were left out and the remaining weights rescaled.") : List.of();
        return new ScoreResult(AssessmentStatus.COMPLETED, score, RiskLevel.of(score), coverage, r,
                results(factors, known), notes);
    }

    private static Factor debtToEquity(FinancialInputs in, Ratios r) {
        String code = "DEBT_TO_EQUITY";
        String label = "Debt to equity";
        if (in.totalDebt() != null && in.equity() != null && in.equity().signum() <= 0) {
            boolean debtFree = in.totalDebt().signum() == 0;
            return new Factor(code, label, null, 15, debtFree ? 0.0 : 100.0,
                    "Equity is zero or negative. This can mean losses, but also large share buybacks.");
        }
        return curve(code, label, r.debtToEquity(), 15, DEBT_TO_EQUITY);
    }

    private static Factor interestCoverage(FinancialInputs in, Ratios r) {
        String code = "INTEREST_COVERAGE";
        String label = "Interest coverage";
        if (in.operatingIncome() != null && in.interestExpense() != null && in.interestExpense().signum() == 0) {
            return new Factor(code, label, null, 25, 0.0, "No interest expense to cover.");
        }
        return curve(code, label, r.interestCoverage(), 25, INTEREST_COVERAGE);
    }

    private static Factor curve(String code, String label, BigDecimal value, int weight, double[][] points) {
        return value == null
                ? new Factor(code, label, null, weight, null, "Not available in the source data.")
                : new Factor(code, label, value, weight, interpolate(value.doubleValue(), points), null);
    }

    static double interpolate(double x, double[][] points) {
        if (x <= points[0][0]) {
            return points[0][1];
        }
        for (int i = 1; i < points.length; i++) {
            if (x <= points[i][0]) {
                double share = (x - points[i - 1][0]) / (points[i][0] - points[i - 1][0]);
                return points[i - 1][1] + share * (points[i][1] - points[i - 1][1]);
            }
        }
        return points[points.length - 1][1];
    }

    private static ScoreResult unscored(AssessmentStatus status, int coverage, Ratios ratios,
                                        List<Factor> factors, String reason) {
        return new ScoreResult(status, null, null, coverage, ratios, results(factors, 0), List.of(reason));
    }

    private static List<FactorResult> results(List<Factor> factors, int knownWeight) {
        return factors.stream().map(f -> new FactorResult(f.code(), f.label(), f.value(), f.weight(),
                f.risk() == null ? null : round(f.risk()),
                f.risk() == null || knownWeight == 0 ? null : round(f.risk() * f.weight() / knownWeight),
                f.note())).toList();
    }

    private static double round(double v) {
        return Math.round(v * 10) / 10.0;
    }
}
