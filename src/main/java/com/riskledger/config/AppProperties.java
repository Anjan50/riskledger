package com.riskledger.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("riskledger")
public record AppProperties(@Valid @NotNull Jwt jwt, @Valid @NotNull Admin admin, @Valid @NotNull Demo demo,
                            @Valid @NotNull Sec sec, @Valid @NotNull Monitor monitor, @Valid @NotNull Seed seed) {

    public record Jwt(@NotNull @Size(min = 32, message = "must be at least 32 characters") String secret,
                      @NotNull Duration ttl) {}

    public record Admin(@NotBlank String username, @NotNull @Size(min = 12, max = 72) String password) {}

    /** @param enabled let anyone look around, read-only, without an account */
    public record Demo(boolean enabled) {}

    public record Sec(@NotNull URI dataUrl, @NotNull URI filesUrl, String contact, @NotNull Duration minInterval) {
        public boolean hasContact() {
            return contact != null && !contact.isBlank();
        }
    }

    public record Monitor(boolean enabled, @NotNull Duration interval, @NotNull Duration initialDelay) {}

    public record Seed(List<String> companies) {}
}
