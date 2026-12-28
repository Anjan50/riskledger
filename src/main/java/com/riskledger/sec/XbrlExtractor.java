package com.riskledger.sec;

import com.fasterxml.jackson.databind.JsonNode;
import com.riskledger.domain.PeriodType;
import com.riskledger.risk.FinancialInputs;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.stereotype.Component;

/**
 * Turns SEC "company facts" into comparable statements, one per 10-K and 10-Q.
 *
 * <ul>
 *   <li>Companies tag the same idea differently, so each figure has an ordered list of accepted tags.
 *   <li>10-Qs report year-to-date flows. They are converted to trailing twelve months:
 *       last fiscal year + this year to date - last year to date.
 *   <li>Each statement only sees facts filed on or before its own filing date. Later restatements must not leak
 *       into historical scores, or the history would look smarter than it was.
 * </ul>
 */
@Component
public class XbrlExtractor {
    /** Fiscal calendars drift by a week or so between years; quarters are 90 days apart, so 15 is unambiguous. */
    private static final int DRIFT_DAYS = 15;
    private static final int YEARS_KEPT = 6;

    private static final List<String> NET_INCOME = List.of("NetIncomeLoss", "ProfitLoss");
    private static final List<String> REVENUE = List.of("Revenues",
            "RevenueFromContractWithCustomerExcludingAssessedTax",
            "RevenueFromContractWithCustomerIncludingAssessedTax", "SalesRevenueNet", "SalesRevenueGoodsNet");
    private static final List<String> OPERATING_INCOME = List.of("OperatingIncomeLoss");
    private static final List<String> PRETAX_INCOME = List.of(
            "IncomeLossFromContinuingOperationsBeforeIncomeTaxesExtraordinaryItemsNoncontrollingInterest",
            "IncomeLossFromContinuingOperationsBeforeIncomeTaxesMinorityInterestAndIncomeLossFromEquityMethodInvestments");
    private static final List<String> INTEREST = List.of("InterestExpense", "InterestExpenseNonoperating",
            "InterestExpenseDebt", "InterestAndDebtExpense", "InterestExpenseBorrowings");
    private static final List<String> EQUITY = List.of("StockholdersEquity",
            "StockholdersEquityIncludingPortionAttributableToNoncontrollingInterest");
    private static final List<String> CURRENT_ASSETS = List.of("AssetsCurrent");
    private static final List<String> CURRENT_LIABILITIES = List.of("LiabilitiesCurrent");
    private static final List<String> DEBT_NONCURRENT =
            List.of("LongTermDebtNoncurrent", "LongTermDebtAndCapitalLeaseObligations");
    private static final List<String> DEBT_ALL_CURRENT = List.of("DebtCurrent");
    private static final List<String> DEBT_CURRENT_PORTION =
            List.of("LongTermDebtCurrent", "LongTermDebtAndCapitalLeaseObligationsCurrent");
    private static final List<String> DEBT_SHORT_TERM = List.of("ShortTermBorrowings", "CommercialPaper");
    private static final List<String> DEBT_LONG_TERM_TOTAL = List.of("LongTermDebt");
    private static final List<String> DEBT_TOTAL = List.of("DebtLongtermAndShorttermCombinedAmount");

    private record Fact(LocalDate start, LocalDate end, BigDecimal value, String form, String accession,
                        LocalDate filed) {
        long days() {
            return ChronoUnit.DAYS.between(start, end);
        }
    }

    private record Report(String accession, String form, LocalDate end, LocalDate filed) {}

    private record Tagged(BigDecimal value, String tag) {}

    public List<ExtractedStatement> extract(JsonNode companyFacts) {
        JsonNode gaap = companyFacts.path("facts").path("us-gaap");
        Map<String, List<Fact>> cache = new HashMap<>();
        List<Report> annual = reports(gaap, cache, true);
        List<Report> quarterly = reports(gaap, cache, false);
        if (annual.isEmpty()) {
            return List.of();
        }
        LocalDate newest = annual.getLast().end();
        LocalDate oldest = newest.minusYears(YEARS_KEPT).minusDays(DRIFT_DAYS);

        SortedMap<LocalDate, ExtractedStatement> byPeriod = new TreeMap<>();
        for (Report r : quarterly) {
            annual.stream().map(Report::end)
                    .filter(e -> e.isBefore(r.end()) && ChronoUnit.DAYS.between(e, r.end()) < 330)
                    .max(Comparator.naturalOrder())
                    .filter(fiscalYearEnd -> r.end().isAfter(oldest))
                    .ifPresent(fiscalYearEnd ->
                            byPeriod.put(r.end(), new View(gaap, cache, r, fiscalYearEnd).statement(PeriodType.TTM)));
        }
        for (Report r : annual) {
            if (r.end().isAfter(oldest)) {
                byPeriod.put(r.end(), new View(gaap, cache, r, r.end()).statement(PeriodType.FY));
            }
        }
        return List.copyOf(byPeriod.values());
    }

    /** One entry per period, from the original filing. Amendments (10-K/A, 10-Q/A) never replace it. */
    private static List<Report> reports(JsonNode gaap, Map<String, List<Fact>> cache, boolean annual) {
        Map<String, Report> byAccession = new HashMap<>();
        for (String tag : NET_INCOME) {
            for (Fact f : facts(gaap, cache, tag)) {
                boolean match = annual ? f.form().equals("10-K") || f.form().equals("10-KT") : f.form().equals("10-Q");
                if (match && f.start() != null && (!annual || isFullYear(f))) {
                    byAccession.merge(f.accession(), new Report(f.accession(), f.form(), f.end(), f.filed()),
                            (a, b) -> a.end().isBefore(b.end()) ? b : a);
                }
            }
        }
        Map<LocalDate, Report> byEnd = new TreeMap<>();
        for (Report r : byAccession.values()) {
            byEnd.merge(r.end(), r, (a, b) -> a.filed().isAfter(b.filed()) ? b : a);
        }
        return new ArrayList<>(byEnd.values());
    }

    private static boolean isFullYear(Fact f) {
        return f.days() >= 345 && f.days() <= 380;
    }

    private static List<Fact> facts(JsonNode gaap, Map<String, List<Fact>> cache, String tag) {
        return cache.computeIfAbsent(tag, t -> {
            List<Fact> facts = new ArrayList<>();
            for (JsonNode n : gaap.path(t).path("units").path("USD")) {
                facts.add(new Fact(n.has("start") ? LocalDate.parse(n.get("start").asText()) : null,
                        LocalDate.parse(n.get("end").asText()), n.get("val").decimalValue(), n.path("form").asText(),
                        n.path("accn").asText(), LocalDate.parse(n.get("filed").asText())));
            }
            return facts;
        });
    }

    /** The filing history as it looked on the day one report was filed. */
    private static final class View {
        private final JsonNode gaap;
        private final Map<String, List<Fact>> cache;
        private final Report report;
        private final LocalDate fiscalYearEnd;
        private final Map<String, String> provenance = new TreeMap<>();
        private final List<String> notes = new ArrayList<>();

        View(JsonNode gaap, Map<String, List<Fact>> cache, Report report, LocalDate fiscalYearEnd) {
            this.gaap = gaap;
            this.cache = cache;
            this.report = report;
            this.fiscalYearEnd = fiscalYearEnd;
        }

        ExtractedStatement statement(PeriodType type) {
            Tagged revenue = flow(REVENUE, 0);
            Tagged priorRevenue = null;
            if (revenue != null) {
                priorRevenue = flow(List.of(revenue.tag()), 1);
                if (priorRevenue == null && (priorRevenue = flow(REVENUE, 1)) != null) {
                    notes.add("Revenue is tagged differently in the two years compared, so growth is approximate.");
                }
            }
            Tagged interest = flow(INTEREST, 0);
            if (interest != null && interest.value().signum() < 0) {
                // Some filers, Disney for one, report the expense as a negative number.
                interest = new Tagged(interest.value().abs(), interest.tag());
            }
            Tagged operating = flow(OPERATING_INCOME, 0);
            if (operating == null && interest != null) {
                Tagged pretax = flow(PRETAX_INCOME, 0);
                if (pretax != null) {
                    operating = new Tagged(pretax.value().add(interest.value()), pretax.tag() + " + " + interest.tag());
                    notes.add("Operating income is not reported; pre-tax income plus interest is used.");
                }
            }
            FinancialInputs inputs = new FinancialInputs(
                    keep("revenue", revenue), keep("priorRevenue", priorRevenue), keep("totalDebt", debt()),
                    keep("equity", balance(EQUITY)), keep("operatingIncome", operating),
                    keep("interestExpense", interest), keep("netIncome", flow(NET_INCOME, 0)),
                    keep("currentAssets", balance(CURRENT_ASSETS)),
                    keep("currentLiabilities", balance(CURRENT_LIABILITIES)), null);
            return new ExtractedStatement(report.end(), type, inputs, report.form(), report.accession(),
                    report.filed(), provenance, notes);
        }

        private BigDecimal keep(String field, Tagged t) {
            if (t == null) {
                return null;
            }
            provenance.put(field, t.tag());
            return t.value();
        }

        private Tagged debt() {
            Tagged shortTerm = balance(DEBT_SHORT_TERM);
            Tagged noncurrent = balance(DEBT_NONCURRENT);
            if (noncurrent != null) {
                Tagged current = balance(DEBT_ALL_CURRENT);
                if (current == null) {
                    current = plus(balance(DEBT_CURRENT_PORTION), shortTerm);
                }
                if (noncurrent.value().signum() == 0 && current == null) {
                    // Seen at Big Lots just before bankruptcy: the debt had become current, without a tag.
                    notes.add("Long-term debt is reported as zero with nothing said about current debt; "
                            + "total debt is treated as unknown.");
                    return null;
                }
                return plus(noncurrent, current);
            }
            Tagged longTerm = balance(DEBT_LONG_TERM_TOTAL);
            if (longTerm != null) {
                return plus(longTerm, shortTerm);
            }
            Tagged total = balance(DEBT_TOTAL);
            if (total == null) {
                notes.add("No company-wide debt total is tagged (some filers only report debt by segment).");
            }
            return total;
        }

        private static Tagged plus(Tagged a, Tagged b) {
            if (a == null || b == null) {
                return a == null ? b : a;
            }
            return new Tagged(a.value().add(b.value()), a.tag() + " + " + b.tag());
        }

        private Tagged balance(List<String> tags) {
            for (String tag : tags) {
                Optional<BigDecimal> v = newest(tag, f -> f.start() == null && f.end().equals(report.end()));
                if (v.isPresent()) {
                    return new Tagged(v.get(), tag);
                }
            }
            return null;
        }

        /** Twelve-month figure for the report's period, or for the same period a number of years earlier. */
        private Tagged flow(List<String> tags, int yearsBack) {
            LocalDate end = report.end().minusYears(yearsBack);
            LocalDate yearEnd = fiscalYearEnd.minusYears(yearsBack);
            for (String tag : tags) {
                Optional<BigDecimal> year = newest(tag, f -> f.start() != null && isFullYear(f) && near(f.end(), yearEnd));
                if (year.isEmpty()) {
                    continue;
                }
                if (report.end().equals(fiscalYearEnd)) {
                    return new Tagged(year.get(), tag);
                }
                long toDate = ChronoUnit.DAYS.between(fiscalYearEnd, report.end());
                Optional<BigDecimal> current = yearToDate(tag, end, toDate);
                Optional<BigDecimal> previous = yearToDate(tag, end.minusYears(1), toDate);
                if (current.isPresent() && previous.isPresent()) {
                    return new Tagged(year.get().add(current.get()).subtract(previous.get()), tag);
                }
            }
            return null;
        }

        private Optional<BigDecimal> yearToDate(String tag, LocalDate end, long days) {
            return newest(tag, f -> f.start() != null && near(f.end(), end) && Math.abs(f.days() - days) <= DRIFT_DAYS);
        }

        private Optional<BigDecimal> newest(String tag, java.util.function.Predicate<Fact> filter) {
            return facts(gaap, cache, tag).stream()
                    .filter(f -> !f.filed().isAfter(report.filed()) && !f.form().endsWith("/A"))
                    .filter(filter)
                    .max(Comparator.comparing(Fact::filed).thenComparing(Fact::accession))
                    .map(Fact::value);
        }

        private static boolean near(LocalDate a, LocalDate b) {
            return Math.abs(ChronoUnit.DAYS.between(a, b)) <= DRIFT_DAYS;
        }
    }
}
