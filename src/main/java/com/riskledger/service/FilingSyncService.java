package com.riskledger.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.riskledger.domain.Company;
import com.riskledger.domain.CompanySource;
import com.riskledger.repository.CompanyRepository;
import com.riskledger.sec.*;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.springframework.stereotype.Service;

/** Brings companies in from SEC EDGAR and keeps them current. */
@Service
public class FilingSyncService {
    /** SEC lists a filing slightly before its figures are available; wait this long for them. */
    private static final Duration FIGURES_GRACE = Duration.ofHours(48);

    private final SecClient sec;
    private final CompanyDirectory directory;
    private final XbrlExtractor extractor;
    private final CompanyRepository companies;
    private final FilingWriter writer;

    public FilingSyncService(SecClient sec, CompanyDirectory directory, XbrlExtractor extractor,
                             CompanyRepository companies, FilingWriter writer) {
        this.sec = sec;
        this.directory = directory;
        this.extractor = extractor;
        this.companies = companies;
        this.writer = writer;
    }

    /**
     * @param asOf optional: load only what had been filed by this date. The next sync then finds the later, real
     *             filings, which shows the monitoring at work without waiting for a company to report.
     */
    public Company importCompany(String identifier, LocalDate asOf) {
        long cik = directory.resolve(identifier);
        if (companies.existsByCik(cik)) {
            throw new ConflictException("This company is already in the portfolio.");
        }
        JsonNode profile = sec.submissions(cik)
                .orElseThrow(() -> new NotFoundException("SEC has no company with CIK " + cik + "."));
        List<ExtractedStatement> found = sec.companyFacts(cik).map(extractor::extract).orElse(List.of());
        List<ExtractedStatement> statements = asOf == null ? found
                : found.stream().filter(s -> !s.filedOn().isAfter(asOf)).toList();
        if (statements.isEmpty()) {
            throw new InvalidRequestException("No usable 10-K or 10-Q figures were found for "
                    + profile.path("name").asText() + (asOf == null ? "" : " filed by " + asOf)
                    + ". Foreign companies that file 20-F reports are not supported.");
        }
        String ticker = profile.path("tickers").path(0).asText(null);
        String sic = profile.path("sic").asText("");
        Company company = Company.fromSec(cik, profile.path("name").asText(), ticker,
                profile.path("sicDescription").asText(null), sic.isBlank() ? null : Integer.valueOf(sic));
        return writer.create(company, statements, asOf == null ? processed(profile, statements) : null);
    }

    /** Checks SEC for a newer report. The large download only happens when there is one. */
    public int sync(long companyId) {
        Company company = companies.findById(companyId).orElseThrow(() -> NotFoundException.company(companyId));
        if (company.getSource() != CompanySource.SEC) {
            throw new ConflictException("This company was entered by hand and has no SEC filings to sync.");
        }
        JsonNode profile = sec.submissions(company.getCik())
                .orElseThrow(() -> new SecUnavailableException("SEC no longer lists this company", null));
        boolean upToDate = Filing.latestReport(profile)
                .map(f -> f.accession().equals(company.getLastAccession())).orElse(true);
        if (upToDate) {
            return writer.append(companyId, List.of(), null);
        }
        List<ExtractedStatement> statements =
                sec.companyFacts(company.getCik()).map(extractor::extract).orElse(List.of());
        return writer.append(companyId, statements, processed(profile, statements));
    }

    /** The newest report's id once its figures have arrived (or are overdue), else null so it is tried again. */
    static String processed(JsonNode profile, List<ExtractedStatement> statements) {
        return Filing.latestReport(profile)
                .filter(f -> statements.stream().anyMatch(s -> f.accession().equals(s.accession()))
                        || f.acceptedAt().plus(FIGURES_GRACE).isBefore(Instant.now()))
                .map(Filing::accession).orElse(null);
    }
}
