package com.riskledger.service;

import static org.assertj.core.api.Assertions.*;

import java.time.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class LoginLimiterTest {
    private Instant now = Instant.parse("2026-01-01T00:00:00Z");
    private final LoginLimiter limiter = new LoginLimiter(new Clock() {
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    });

    private void attempts(String name, int count) {
        for (int i = 0; i < count; i++) {
            limiter.beforeAttempt(name);
        }
    }

    @Test
    void pausesAfterTheLimitWhateverTheLetterCase() {
        attempts("admin", 10);
        assertThatThrownBy(() -> limiter.beforeAttempt("ADMIN")).isInstanceOf(TooManyAttemptsException.class)
                .hasMessageContaining("15 minutes");
        assertThatCode(() -> limiter.beforeAttempt("someone-else")).doesNotThrowAnyException();
    }

    @Test
    void opensAgainWhenTheWindowEndsEvenIfGuessingContinued() {
        attempts("admin", 10);
        now = now.plus(Duration.ofMinutes(14));
        assertThatThrownBy(() -> limiter.beforeAttempt("admin")).isInstanceOf(TooManyAttemptsException.class);
        now = now.plus(Duration.ofMinutes(1));
        assertThatCode(() -> limiter.beforeAttempt("admin")).doesNotThrowAnyException();
    }

    @Test
    void successClearsTheCount() {
        attempts("admin", 9);
        limiter.succeeded("admin");
        assertThatCode(() -> attempts("admin", 10)).doesNotThrowAnyException();
    }

    @Test
    void parallelGuessesCannotExceedTheLimit() throws Exception {
        AtomicInteger allowed = new AtomicInteger();
        try (ExecutorService pool = Executors.newFixedThreadPool(8)) {
            for (int i = 0; i < 200; i++) {
                pool.submit(() -> {
                    limiter.beforeAttempt("admin");
                    return allowed.incrementAndGet();
                });
            }
        }
        assertThat(allowed).hasValue(10);
    }
}
