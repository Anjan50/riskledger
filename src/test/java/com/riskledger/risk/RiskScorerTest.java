package com.riskledger.risk;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class RiskScorerTest {
    private final RiskScorer scorer = new RiskScorer();

    private static BigDecimal n(String v) {
        return v == null ? null : new BigDecimal(v);
    }

    private static FinancialInputs inputs(String revenue, String prior, String debt, String equity, String ebit,
                                          String interest, String net, String assets, String liabilities, String paid) {
        return new FinancialInputs(n(revenue), n(prior), n(debt), n(equity), n(ebit), n(interest), n(net),
                n(assets), n(liabilities), n(paid));
    }

    @Test
    void healthyCompanyIsLowAndPointsAddUpToTheScore() {
        var r = scorer.score(inputs("2500000", "2300000", "750000", "1200000", "400000", "45000", "260000",
                "900000", "500000", "0.99"), 7372);
        assertThat(r.status()).isEqualTo(AssessmentStatus.COMPLETED);
        assertThat(r.level()).isEqualTo(RiskLevel.LOW);
        assertThat(r.ratios().debtToRevenue()).isEqualByComparingTo("0.30");
        assertThat(r.factors()).hasSize(7);
        assertThat(r.factors().stream().mapToDouble(FactorResult::points).sum()).isCloseTo(r.score(), within(1.0));
    }

    @Test
    void distressedCompanyIsHigh() {
        var r = scorer.score(inputs("100", "130", "150", "-20", "-10", "12", "-25", "20", "50", null), 5331);
        assertThat(r.level()).isEqualTo(RiskLevel.HIGH);
        assertThat(r.score()).isGreaterThan(90);
    }

    @Test
    void negativeEquityIsMaximumRiskForThatFactorNotANegativeRatio() {
        var r = scorer.score(inputs("100", "95", "40", "-5", "30", "3", "20", "20", "15", null), 5812);
        var factor = r.factors().stream().filter(f -> f.code().equals("DEBT_TO_EQUITY")).findFirst().orElseThrow();
        assertThat(factor.risk()).isEqualTo(100);
        assertThat(factor.value()).isNull();
        assertThat(r.ratios().debtToEquity()).isNull();
    }

    @Test
    void missingFactorIsLeftOutNotScoredAsZero() {
        var full = scorer.score(inputs("100", "95", "80", "50", "5", "4", "2", "20", "15", null), 5812);
        var noInterest = scorer.score(inputs("100", "95", "80", "50", "5", null, "2", "20", "15", null), 5812);
        assertThat(noInterest.status()).isEqualTo(AssessmentStatus.COMPLETED);
        assertThat(noInterest.coverage()).isEqualTo(75);
        assertThat(noInterest.score()).isGreaterThan(40).isLessThan(full.score());
    }

    @Test
    void unknownDebtMeansNoScore() {
        var r = scorer.score(inputs("100", "95", null, "50", "5", "4", "2", "20", "15", null), 3711);
        assertThat(r.status()).isEqualTo(AssessmentStatus.INSUFFICIENT_DATA);
        assertThat(r.score()).isNull();
        assertThat(r.level()).isNull();
    }

    @Test
    void tooFewInputsMeansNoScoreEvenWithPaymentHistory() {
        var r = scorer.score(inputs("100", null, "10", null, null, null, null, null, null, "1"), null);
        assertThat(r.status()).isEqualTo(AssessmentStatus.INSUFFICIENT_DATA);
        assertThat(r.coverage()).isEqualTo(20);
    }

    @ParameterizedTest
    @CsvSource({"5999,COMPLETED", "6000,UNSUPPORTED_SECTOR", "6799,UNSUPPORTED_SECTOR", "6800,COMPLETED"})
    void financialSectorIsNotScored(int sic, AssessmentStatus expected) {
        assertThat(scorer.score(inputs("100", "95", "80", "50", "5", "4", "2", "20", "15", null), sic).status())
                .isEqualTo(expected);
    }

    @Test
    void latePaymentsRaiseTheScore() {
        var good = scorer.score(inputs("100", "95", "30", "50", "10", "2", "6", "20", "15", "1"), null);
        var bad = scorer.score(inputs("100", "95", "30", "50", "10", "2", "6", "20", "15", "0.70"), null);
        assertThat(bad.score()).isGreaterThan(good.score() + 10);
    }

    @Test
    void moreDebtNeverLowersTheScore() {
        int last = 0;
        for (int debt = 0; debt <= 400; debt += 5) {
            int score = scorer.score(inputs("100", "95", "" + debt, "50", "10", "2", "6", "20", "15", null), null).score();
            assertThat(score).isGreaterThanOrEqualTo(last);
            last = score;
        }
    }

    @ParameterizedTest
    @CsvSource({"0,LOW", "34,LOW", "35,MEDIUM", "59,MEDIUM", "60,HIGH", "100,HIGH"})
    void levelBoundaries(int score, RiskLevel expected) {
        assertThat(RiskLevel.of(score)).isEqualTo(expected);
    }

    @Test
    void zeroRevenueDoesNotDivideByZero() {
        assertThat(scorer.score(inputs("0", "0", "10", "50", "-5", "1", "-6", "20", "15", null), null).status())
                .isEqualTo(AssessmentStatus.INSUFFICIENT_DATA);
    }
}
