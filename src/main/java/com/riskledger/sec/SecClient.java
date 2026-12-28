package com.riskledger.sec;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.riskledger.config.AppProperties;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Optional;
import java.util.zip.GZIPInputStream;
import org.springframework.stereotype.Component;

/**
 * Calls the public SEC EDGAR data API. SEC allows 10 requests a second per client; requests here are spaced out
 * process-wide to stay below that, and temporary failures are retried with a growing delay.
 */
@Component
public class SecClient {
    private static final int ATTEMPTS = 3;

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final ObjectMapper json;
    private final AppProperties.Sec config;
    private long nextSlot;

    public SecClient(ObjectMapper json, AppProperties props) {
        this.json = json;
        this.config = props.sec();
    }

    /** Company profile and list of recent filings; empty when SEC has no such company. */
    public Optional<JsonNode> submissions(long cik) {
        return get(config.dataUrl().resolve("/submissions/CIK%010d.json".formatted(cik)));
    }

    /** Every number the company has tagged in its filings; empty when it never filed structured data. */
    public Optional<JsonNode> companyFacts(long cik) {
        return get(config.dataUrl().resolve("/api/xbrl/companyfacts/CIK%010d.json".formatted(cik)));
    }

    /** All listed tickers. SEC only serves this file to clients that declare a contact address. */
    public Optional<JsonNode> tickerDirectory() {
        return get(config.filesUrl().resolve("/files/company_tickers.json"));
    }

    private Optional<JsonNode> get(URI uri) {
        String agent = config.hasContact() ? "RiskLedger/1.0 " + config.contact().strip() : "RiskLedger/1.0";
        HttpRequest request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(30))
                .header("User-Agent", agent).header("Accept-Encoding", "gzip").build();
        IOException last = null;
        try {
            for (int attempt = 1; attempt <= ATTEMPTS; attempt++) {
                awaitSlot();
                try {
                    HttpResponse<InputStream> response =
                            http.send(request, HttpResponse.BodyHandlers.ofInputStream());
                    try (InputStream body = response.body()) {
                        int status = response.statusCode();
                        if (status == 200) {
                            boolean gzip = response.headers().firstValue("Content-Encoding")
                                    .filter("gzip"::equalsIgnoreCase).isPresent();
                            return Optional.of(json.readTree(gzip ? new GZIPInputStream(body) : body));
                        }
                        if (status == 404) {
                            return Optional.empty();
                        }
                        last = new IOException("HTTP " + status + " from " + uri.getHost());
                        if (status != 429 && status < 500) {
                            break;
                        }
                    }
                } catch (IOException e) {
                    last = e;
                }
                if (attempt < ATTEMPTS) {
                    Thread.sleep(500L << attempt);
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new SecUnavailableException("Interrupted while calling SEC", e);
        }
        throw new SecUnavailableException("SEC EDGAR did not answer: " + last.getMessage(), last);
    }

    private void awaitSlot() throws InterruptedException {
        long wait;
        synchronized (this) {
            long now = System.nanoTime();
            long slot = nextSlot == 0 ? now : Math.max(now, nextSlot);
            nextSlot = slot + config.minInterval().toNanos();
            wait = slot - now;
        }
        if (wait > 0) {
            Thread.sleep(Duration.ofNanos(wait));
        }
    }
}
