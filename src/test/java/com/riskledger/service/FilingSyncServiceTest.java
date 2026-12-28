package com.riskledger.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.riskledger.domain.Company;
import com.riskledger.repository.CompanyRepository;
import com.riskledger.sec.*;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class FilingSyncServiceTest {
    @Mock SecClient sec;
    @Mock CompanyDirectory directory;
    @Mock CompanyRepository companies;
    @Mock FilingWriter writer;
    private FilingSyncService service;

    @BeforeEach
    void setUp() {
        service = new FilingSyncService(sec, directory, new XbrlExtractor(), companies, writer);
    }

    private static JsonNode profile(String accession, Instant accepted) {
        try {
            return new ObjectMapper().readTree("""
                    {"name":"ACME","tickers":["ACME"],"sic":"3571","sicDescription":"Computers",
                     "filings":{"recent":{"form":["8-K","10-K"],"accessionNumber":["x","%s"],
                     "acceptanceDateTime":["2026-01-01T00:00:00.000Z","%s"]}}}""".formatted(accession, accepted));
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    private Company known(String lastAccession) {
        Company c = Company.fromSec(1, "ACME", "ACME", null, 3571);
        c.markChecked(lastAccession);
        when(companies.findById(7L)).thenReturn(Optional.of(c));
        return c;
    }

    @Test
    void skipsTheLargeDownloadWhenNothingIsNew() {
        known("0001-2024-FY");
        when(sec.submissions(1)).thenReturn(Optional.of(profile("0001-2024-FY", Instant.now())));
        service.sync(7);
        verify(sec, never()).companyFacts(anyLong());
    }

    @Test
    void remembersAFilingOnceItsFiguresHaveArrived() {
        known("old");
        when(sec.submissions(1)).thenReturn(Optional.of(profile("0001-2024-FY", Instant.now())));
        when(sec.companyFacts(1)).thenReturn(Optional.of(new FactsBuilder().year(2024, 100, 5, 20).build()));
        service.sync(7);
        verify(writer).append(eq(7L), anyList(), eq("0001-2024-FY"));
    }

    @Test
    void triesAgainWhenFiguresLagBehindTheFiling() {
        known("old");
        when(sec.submissions(1)).thenReturn(Optional.of(profile("0001-2025-FY", Instant.now())));
        when(sec.companyFacts(1)).thenReturn(Optional.of(new FactsBuilder().year(2024, 100, 5, 20).build()));
        service.sync(7);
        verify(writer).append(eq(7L), anyList(), isNull());
    }

    @Test
    void stopsWaitingForFiguresThatNeverCome() {
        known("old");
        when(sec.submissions(1)).thenReturn(Optional.of(profile("0001-2025-FY", Instant.parse("2026-01-01T00:00:00Z"))));
        when(sec.companyFacts(1)).thenReturn(Optional.empty());
        service.sync(7);
        verify(writer).append(7L, List.of(), "0001-2025-FY");
    }

    @Test
    void importAsOfADateHidesLaterFilingsAndLeavesThemForTheNextSync() {
        when(directory.resolve("ACME")).thenReturn(1L);
        when(sec.submissions(1)).thenReturn(Optional.of(profile("0001-2024-FY", Instant.now())));
        when(sec.companyFacts(1)).thenReturn(Optional.of(
                new FactsBuilder().year(2023, 90, 5, 20).year(2024, 100, 5, 20).build()));
        service.importCompany("ACME", LocalDate.of(2024, 6, 1));
        ArgumentCaptor<List<ExtractedStatement>> stored = ArgumentCaptor.captor();
        verify(writer).create(any(), stored.capture(), isNull());
        assertThat(stored.getValue()).extracting(ExtractedStatement::periodEnd)
                .containsExactly(LocalDate.of(2023, 12, 31));
    }

    @Test
    void refusesToImportTwiceWithoutCallingSec() {
        when(directory.resolve("ACME")).thenReturn(1L);
        when(companies.existsByCik(1)).thenReturn(true);
        assertThatThrownBy(() -> service.importCompany("ACME", null)).isInstanceOf(ConflictException.class);
        verifyNoInteractions(sec);
    }

    @Test
    void handEnteredCompaniesCannotBeSynced() {
        when(companies.findById(7L)).thenReturn(Optional.of(Company.manual("Local", null, null, null)));
        assertThatThrownBy(() -> service.sync(7)).isInstanceOf(ConflictException.class);
    }
}
