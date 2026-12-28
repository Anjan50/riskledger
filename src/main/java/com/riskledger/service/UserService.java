package com.riskledger.service;

import com.riskledger.config.AppProperties;
import com.riskledger.domain.AppUser;
import com.riskledger.domain.Role;
import com.riskledger.repository.AppUserRepository;
import java.time.Instant;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UserService {
    public record Token(String accessToken, Instant expiresAt, String role) {}

    private final AuthenticationManager authentication;
    private final JwtEncoder jwt;
    private final AppProperties props;
    private final AppUserRepository users;
    private final PasswordEncoder encoder;
    private final LoginLimiter limiter;

    public UserService(AuthenticationManager authentication, JwtEncoder jwt, AppProperties props,
                       AppUserRepository users, PasswordEncoder encoder, LoginLimiter limiter) {
        this.authentication = authentication;
        this.jwt = jwt;
        this.props = props;
        this.users = users;
        this.encoder = encoder;
        this.limiter = limiter;
    }

    public Token login(String username, String password) {
        limiter.beforeAttempt(username);
        authentication.authenticate(UsernamePasswordAuthenticationToken.unauthenticated(username, password));
        limiter.succeeded(username);
        return issue(username, users.findByUsername(username).orElseThrow().getRole());
    }

    public boolean demoEnabled() {
        return props.demo().enabled();
    }

    /** A read-only token without an account, so there is no shared password to publish, guess or lock out. */
    public Token demo() {
        if (!demoEnabled()) {
            throw new NotFoundException("The demo sign-in is turned off.");
        }
        return issue("demo-visitor", Role.VIEWER);
    }

    private Token issue(String username, Role role) {
        Instant now = Instant.now();
        Instant expires = now.plus(props.jwt().ttl());
        JwtClaimsSet claims = JwtClaimsSet.builder().issuer("riskledger").subject(username)
                .issuedAt(now).expiresAt(expires).claim("role", role.name()).build();
        String token = jwt.encode(JwtEncoderParameters.from(
                JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
        return new Token(token, expires, role.name());
    }

    @Transactional
    public AppUser create(String username, String password, Role role) {
        if (users.findByUsername(username).isPresent()) {
            throw new ConflictException("User " + username + " already exists.");
        }
        return users.save(new AppUser(username, encoder.encode(password), role));
    }
}
