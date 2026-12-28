package com.riskledger.sec;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.riskledger.config.AppProperties;
import com.riskledger.service.InvalidRequestException;
import java.io.IOException;
import java.io.InputStream;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import org.springframework.stereotype.Component;

/** Resolves a ticker or CIK (SEC company number). */
@Component
public class CompanyDirectory {
    private static final Duration MAX_AGE = Duration.ofHours(24);

    private final SecClient sec;
    private final boolean fullDirectory;
    private final Map<String, Long> bundled;
    private Map<String, Long> downloaded = Map.of();
    private Instant downloadedAt = Instant.EPOCH;

    public CompanyDirectory(SecClient sec, AppProperties props, ObjectMapper json) throws IOException {
        this.sec = sec;
        this.fullDirectory = props.sec().hasContact();
        try (InputStream in = getClass().getResourceAsStream("/known-tickers.json")) {
            this.bundled = json.readValue(in, new TypeReference<>() {});
        }
    }

    public long resolve(String identifier) {
        String id = identifier.strip().toUpperCase(Locale.ROOT);
        if (id.matches("\\d{1,10}")) {
            return Long.parseLong(id);
        }
        Long cik = bundled.get(id);
        if (cik == null && fullDirectory) {
            cik = download().get(id);
        }
        if (cik == null) {
            throw new InvalidRequestException(fullDirectory
                    ? "SEC lists no company with ticker " + id + "."
                    : "Ticker " + id + " is not in the built-in list. Use the company's CIK number, "
                            + "or set SEC_CONTACT to enable lookup of every listed ticker.");
        }
        return cik;
    }

    private synchronized Map<String, Long> download() {
        if (downloadedAt.plus(MAX_AGE).isBefore(Instant.now())) {
            JsonNode all = sec.tickerDirectory()
                    .orElseThrow(() -> new SecUnavailableException("SEC ticker list not found", null));
            Map<String, Long> map = new HashMap<>();
            all.forEach(n -> map.put(n.path("ticker").asText().toUpperCase(Locale.ROOT), n.path("cik_str").asLong()));
            downloaded = map;
            downloadedAt = Instant.now();
        }
        return downloaded;
    }
}
