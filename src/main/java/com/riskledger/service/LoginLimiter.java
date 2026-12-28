package com.riskledger.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Slows down password guessing: after a number of failures, sign-in for that username pauses for a while.
 *
 * <p>It counts by username rather than by address, because behind a hosting proxy the address can be forged or shared.
 * The price is that someone can pause sign-in for a name they know. People already signed in are not affected.
 */
@Component
public class LoginLimiter {
    static final int MAX_ATTEMPTS = 10;
    static final Duration WINDOW = Duration.ofMinutes(15);
    private static final int CLEAN_UP_ABOVE = 1_000;

    private record Attempts(int count, Instant resetAt) {}

    private final Map<String, Attempts> attempts = new ConcurrentHashMap<>();
    private final Clock clock;

    @Autowired
    public LoginLimiter() {
        this(Clock.systemUTC());
    }

    LoginLimiter(Clock clock) {
        this.clock = clock;
    }

    /** Counts the attempt before the password is checked, so parallel guesses cannot slip past the limit. */
    public void beforeAttempt(String username) {
        Instant now = clock.instant();
        if (attempts.size() > CLEAN_UP_ABOVE) {
            attempts.values().removeIf(a -> !a.resetAt().isAfter(now));
        }
        Attempts current = attempts.compute(key(username), (k, a) -> a == null || !a.resetAt().isAfter(now)
                ? new Attempts(1, now.plus(WINDOW)) : new Attempts(a.count() + 1, a.resetAt()));
        if (current.count() > MAX_ATTEMPTS) {
            throw new TooManyAttemptsException(Duration.between(now, current.resetAt()));
        }
    }

    public void succeeded(String username) {
        attempts.remove(key(username));
    }

    private static String key(String username) {
        return username.toLowerCase(Locale.ROOT);
    }
}
