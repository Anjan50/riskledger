package com.riskledger.web;

import com.riskledger.domain.*;
import com.riskledger.risk.*;
import com.riskledger.service.RiskService;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** Request and response bodies, kept apart from the entities so the API and schema can change independently. */
public final class Dtos {
    private Dtos() {}

    public record LoginRequest(@NotBlank @Size(max = 60) String username,
                               @NotBlank @Size(max = 72) String password) {}

    public record SignInOptions(boolean demo) {}

    public record UserRequest(@NotBlank @Size(max = 60) String username,
                              @NotNull @Size(min = 12, max = 72) String password, @NotNull Role role) {}

    public record UserResponse(Long id, String username, Role role) {}

    public record CompanyRequest(@NotBlank @Size(max = 200) String name, @Size(max = 20) String ticker,
                                 @Size(max = 200) String industry, @Min(100) @Max(9999) Integer sic) {}

    public record ImportRequest(
            @NotBlank @Pattern(regexp = "[A-Za-z0-9.\\-]{1,10}", message = "must be a ticker or CIK number")
            String identifier,
            @Past LocalDate asOf) {}

    public record CompanyResponse(Long id, String name, CompanySource source, String ticker, Long cik, Integer sic,
                                  String industry, Integer riskScore, RiskLevel riskLevel, AssessmentStatus status,
                                  LocalDate periodEnd, Instant lastCheckedAt) {
        static CompanyResponse of(Company c) {
            return new CompanyResponse(c.getId(), c.getName(), c.getSource(), c.getTicker(), c.getCik(), c.getSic(),
                    c.getIndustry(), c.getLatestScore(), c.getLatestLevel(), c.getLatestStatus(),
                    c.getLatestPeriod(), c.getLastCheckedAt());
        }
    }

    public record FinancialsRequest(
            @NotNull Long companyId, @NotNull @PastOrPresent LocalDate periodEnd,
            @NotNull @PositiveOrZero @Digits(integer = 18, fraction = 2) BigDecimal annualRevenue,
            @NotNull @PositiveOrZero @Digits(integer = 18, fraction = 2) BigDecimal totalDebt,
            @PositiveOrZero @Digits(integer = 18, fraction = 2) BigDecimal priorYearRevenue,
            @Digits(integer = 18, fraction = 2) BigDecimal shareholderEquity,
            @Digits(integer = 18, fraction = 2) BigDecimal operatingIncome,
            @PositiveOrZero @Digits(integer = 18, fraction = 2) BigDecimal interestExpense,
            @Digits(integer = 18, fraction = 2) BigDecimal netIncome,
            @PositiveOrZero @Digits(integer = 18, fraction = 2) BigDecimal currentAssets,
            @PositiveOrZero @Digits(integer = 18, fraction = 2) BigDecimal currentLiabilities,
            @DecimalMin("0") @DecimalMax("1") @Digits(integer = 1, fraction = 4) BigDecimal onTimePaymentRate) {
        FinancialInputs inputs() {
            return new FinancialInputs(annualRevenue, priorYearRevenue, totalDebt, shareholderEquity, operatingIncome,
                    interestExpense, netIncome, currentAssets, currentLiabilities, onTimePaymentRate);
        }
    }

    public record StatementResponse(Long id, LocalDate periodEnd, PeriodType periodType, FinancialInputs figures,
                                    String form, LocalDate filedOn, String sourceUrl,
                                    Map<String, String> provenance, List<String> notes) {
        static StatementResponse of(FinancialStatement s, Long cik) {
            String url = s.getAccession() == null || cik == null ? null
                    : "https://www.sec.gov/Archives/edgar/data/%d/%s/%s-index.htm"
                            .formatted(cik, s.getAccession().replace("-", ""), s.getAccession());
            return new StatementResponse(s.getId(), s.getPeriodEnd(), s.getPeriodType(), s.inputs(), s.getForm(),
                    s.getFiledOn(), url, s.getProvenance(), s.getNotes());
        }
    }

    public record AssessRequest(@NotNull Long companyId) {}

    public record AssessmentResponse(
            Long assessmentId, Long companyId, String companyName, LocalDate periodEnd, PeriodType periodType,
            BigDecimal annualRevenue, BigDecimal totalDebt, BigDecimal debtToRevenueRatio, Integer riskScore,
            RiskLevel riskLevel, AssessmentStatus status, int dataCoverage, Ratios ratios,
            List<FactorResult> factors, List<String> notes, String modelVersion, Instant assessedAt) {
        static AssessmentResponse of(RiskAssessment a) {
            FinancialInputs in = a.getStatement().inputs();
            return new AssessmentResponse(a.getId(), a.getCompany().getId(), a.getCompany().getName(),
                    a.getPeriodEnd(), a.getStatement().getPeriodType(), in.revenue(), in.totalDebt(),
                    a.getRatios().debtToRevenue(), a.getScore(), a.getLevel(), a.getStatus(), a.getCoverage(),
                    a.getRatios(), a.getFactors(), a.getNotes(), a.getModelVersion(), a.getAssessedAt());
        }
    }

    public record ReportResponse(CompanyResponse company, AssessmentResponse assessment, StatementResponse statement,
                                 LocalDate previousPeriodEnd, Integer previousScore,
                                 List<RiskService.FactorChange> changes, String disclaimer) {
        static ReportResponse of(RiskService.Report r) {
            Company c = r.assessment().getCompany();
            return new ReportResponse(CompanyResponse.of(c), AssessmentResponse.of(r.assessment()),
                    StatementResponse.of(r.assessment().getStatement(), c.getCik()),
                    r.previous() == null ? null : r.previous().getPeriodEnd(),
                    r.previous() == null ? null : r.previous().getScore(), r.changes(),
                    "Simplified rule-based score for demonstration. Not a credit rating or investment advice.");
        }
    }

    public record SyncResponse(int newStatements, CompanyResponse company) {}
}
