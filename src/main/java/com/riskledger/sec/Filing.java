package com.riskledger.sec;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;

/** The newest annual or quarterly report listed for a company. */
public record Filing(String accession, String form, Instant acceptedAt) {
    private static final Set<String> REPORTS = Set.of("10-K", "10-Q", "10-KT");

    public static Optional<Filing> latestReport(JsonNode submissions) {
        JsonNode recent = submissions.path("filings").path("recent");
        JsonNode forms = recent.path("form");
        for (int i = 0; i < forms.size(); i++) { // newest first
            if (REPORTS.contains(forms.get(i).asText())) {
                return Optional.of(new Filing(recent.path("accessionNumber").path(i).asText(),
                        forms.get(i).asText(), Instant.parse(recent.path("acceptanceDateTime").path(i).asText())));
            }
        }
        return Optional.empty();
    }
}
