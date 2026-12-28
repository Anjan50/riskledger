package com.riskledger.sec;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.riskledger.config.AppProperties;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.GZIPOutputStream;
import org.junit.jupiter.api.*;

class SecClientTest {
    private HttpServer server;
    private final AtomicInteger calls = new AtomicInteger();
    private volatile int[] statuses = {200};
    private volatile String agent;

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", x -> {
            int call = calls.getAndIncrement();
            agent = x.getRequestHeaders().getFirst("User-Agent");
            var out = new ByteArrayOutputStream();
            try (var gz = new GZIPOutputStream(out)) {
                gz.write("{\"name\":\"ACME\"}".getBytes());
            }
            x.getResponseHeaders().add("Content-Encoding", "gzip");
            x.sendResponseHeaders(statuses[Math.min(call, statuses.length - 1)], out.size());
            x.getResponseBody().write(out.toByteArray());
            x.close();
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private SecClient client(Duration interval) {
        URI base = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
        return new SecClient(new ObjectMapper(), new AppProperties(null, null, null,
                new AppProperties.Sec(base, base, "ops@example.com", interval), null, null));
    }

    @Test
    void readsCompressedJsonAndIdentifiesItself() {
        assertThat(client(Duration.ZERO).submissions(1).orElseThrow().path("name").asText()).isEqualTo("ACME");
        assertThat(agent).isEqualTo("RiskLedger/1.0 ops@example.com");
    }

    @Test
    void retriesWhenThrottled() {
        statuses = new int[] {429, 200};
        assertThat(client(Duration.ZERO).submissions(1)).isPresent();
        assertThat(calls).hasValue(2);
    }

    @Test
    void unknownCompanyIsEmptyWithoutRetry() {
        statuses = new int[] {404};
        assertThat(client(Duration.ZERO).submissions(1)).isEmpty();
        assertThat(calls).hasValue(1);
    }

    @Test
    void refusalIsNotRetried() {
        statuses = new int[] {403};
        assertThatThrownBy(() -> client(Duration.ZERO).submissions(1)).isInstanceOf(SecUnavailableException.class);
        assertThat(calls).hasValue(1);
    }

    @Test
    void spacesRequestsOut() {
        var client = client(Duration.ofMillis(100));
        long start = System.nanoTime();
        for (int i = 0; i < 4; i++) {
            client.submissions(1);
        }
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isGreaterThanOrEqualTo(Duration.ofMillis(300));
    }
}
