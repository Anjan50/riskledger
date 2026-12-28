package com.riskledger.sec;

import static org.assertj.core.api.Assertions.assertThat;

import com.riskledger.domain.PeriodType;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class XbrlExtractorTest {
    private final XbrlExtractor extractor = new XbrlExtractor();

    @Test
    void readsAFiscalYearWithPriorRevenueAndTotalDebt() {
        var s = extractor.extract(new FactsBuilder().year(2023, 1000, 50, 200).year(2024, 1100, 60, 250).build());
        assertThat(s).hasSize(2);
        var latest = s.getLast();
        assertThat(latest.periodType()).isEqualTo(PeriodType.FY);
        assertThat(latest.periodEnd()).isEqualTo("2024-12-31");
        assertThat(latest.inputs().revenue()).isEqualByComparingTo("1100");
        assertThat(latest.inputs().priorRevenue()).isEqualByComparingTo("1000");
        assertThat(latest.inputs().totalDebt()).isEqualByComparingTo("255");
        assertThat(latest.provenance()).containsEntry("totalDebt", "LongTermDebtNoncurrent + LongTermDebtCurrent");
    }

    @Test
    void turnsYearToDateFiguresIntoTrailingTwelveMonths() {
        var facts = new FactsBuilder().year(2022, 900, 40, 200).year(2023, 1000, 50, 200);
        quarter(facts, 2022, 400, 18);
        quarter(facts, 2023, 450, 20);
        quarter(facts, 2024, 600, 35);
        var latest = extractor.extract(facts.build()).getLast();
        assertThat(latest.periodType()).isEqualTo(PeriodType.TTM);
        assertThat(latest.periodEnd()).isEqualTo("2024-06-30");
        assertThat(latest.inputs().revenue()).isEqualByComparingTo("1150");     // 1000 + 600 - 450
        assertThat(latest.inputs().priorRevenue()).isEqualByComparingTo("950"); // 900 + 450 - 400
        assertThat(latest.inputs().netIncome()).isEqualByComparingTo("65");
    }

    @Test
    void ignoresTheSingleQuarterFigureReportedNextToTheYearToDateOne() {
        var facts = new FactsBuilder().year(2022, 900, 40, 200).year(2023, 1000, 50, 200);
        quarter(facts, 2023, 450, 20);
        quarter(facts, 2024, 600, 35);
        facts.flow("Revenues", "2024-04-01", "2024-06-30", 310, "10-Q", "0001-2024-Q2", "2024-08-01");
        assertThat(extractor.extract(facts.build()).getLast().inputs().revenue()).isEqualByComparingTo("1150");
    }

    @Test
    void laterRestatementsDoNotLeakIntoHistory() {
        var facts = new FactsBuilder().year(2023, 1000, 50, 200).year(2024, 1100, 60, 250)
                .flow("Revenues", "2023-01-01", "2023-12-31", 700, "10-K", "0001-2024-FY", "2025-02-15");
        var s = extractor.extract(facts.build());
        assertThat(s.getFirst().inputs().revenue()).isEqualByComparingTo("1000");
        assertThat(s.getLast().inputs().priorRevenue()).isEqualByComparingTo("700");
    }

    @Test
    void ignoresAmendmentsFiledInTheWrongScale() { // Spirit Airlines' 10-K/A reports thousands as dollars
        var facts = new FactsBuilder().year(2024, 1_000_000, 50_000, 200_000)
                .flow("NetIncomeLoss", "2024-01-01", "2024-12-31", 50, "10-K/A", "0001-2024-A", "2025-02-15");
        assertThat(extractor.extract(facts.build()).getLast().inputs().netIncome()).isEqualByComparingTo("50000");
    }

    @Test
    void readsInterestReportedAsANegativeNumber() { // Disney
        var facts = new FactsBuilder().year(2024, 1000, 50, 200)
                .flow("InterestExpense", "2024-01-01", "2024-12-31", -12, "10-K", "0001-2024-ZZ", "2025-02-15");
        assertThat(extractor.extract(facts.build()).getLast().inputs().interestExpense()).isEqualByComparingTo("12");
    }

    @Test
    void unexplainedZeroDebtIsUnknownNotDebtFree() { // Big Lots
        String end = "2024-12-31";
        var facts = new FactsBuilder()
                .flow("NetIncomeLoss", "2024-01-01", end, -50, "10-K", "a", "2025-02-15")
                .balance("LongTermDebtNoncurrent", end, 0, "10-K", "a", "2025-02-15");
        var s = extractor.extract(facts.build()).getLast();
        assertThat(s.inputs().totalDebt()).isNull();
        assertThat(s.notes()).anyMatch(n -> n.contains("unknown"));
    }

    @Test
    void followsAFiftyTwoWeekCalendar() {
        var facts = new FactsBuilder()
                .flow("NetIncomeLoss", "2022-10-02", "2023-09-30", 90, "10-K", "a", "2023-11-03")
                .flow("Revenues", "2022-10-02", "2023-09-30", 900, "10-K", "a", "2023-11-03")
                .flow("NetIncomeLoss", "2023-10-01", "2024-09-28", 95, "10-K", "b", "2024-11-01")
                .flow("Revenues", "2023-10-01", "2024-09-28", 950, "10-K", "b", "2024-11-01");
        var latest = extractor.extract(facts.build()).getLast();
        assertThat(latest.periodEnd()).isEqualTo(LocalDate.of(2024, 9, 28));
        assertThat(latest.inputs().priorRevenue()).isEqualByComparingTo("900");
    }

    @Test
    void returnsNothingForCompaniesWithoutUsGaapReports() {
        assertThat(extractor.extract(new FactsBuilder().build())).isEmpty();
    }

    private static void quarter(FactsBuilder f, int year, long revenue, long net) {
        String accn = "0001-" + year + "-Q2";
        f.flow("Revenues", year + "-01-01", year + "-06-30", revenue, "10-Q", accn, year + "-08-01")
                .flow("NetIncomeLoss", year + "-01-01", year + "-06-30", net, "10-Q", accn, year + "-08-01");
    }
}
