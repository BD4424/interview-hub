package com.prephub.auth;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class AuthService {

    public record LoginRequest(String username, String password) {}
    public record LoginResponse(String token, String username, Instant expiresAt) {}

    static final int MAX_FAILURES = 5;
    static final Duration LOCK_FOR = Duration.ofMinutes(15);
    private static final String GENERIC = "Invalid username or password";

    private final JdbcTemplate jdbc;
    private final PasswordEncoder encoder;
    private final JwtService jwt;
    /** Burns the same BCrypt time for unknown usernames, so response time doesn't reveal which usernames exist. */
    private final String dummyHash;
    private final Map<String, Failures> failures = new ConcurrentHashMap<>();

    private static final class Failures { int count; Instant lockedUntil; }

    public AuthService(JdbcTemplate jdbc, PasswordEncoder encoder, JwtService jwt) {
        this.jdbc = jdbc;
        this.encoder = encoder;
        this.jwt = jwt;
        this.dummyHash = encoder.encode("not-a-real-password");
    }

    public LoginResponse login(LoginRequest r) {
        String username = normalise(r == null ? null : r.username());
        String password = r == null || r.password() == null ? "" : r.password();
        if (username.isEmpty() || password.isEmpty())
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Username and password are required");

        Failures f = failures.get(username);
        if (f != null && f.lockedUntil != null && f.lockedUntil.isAfter(Instant.now())) {
            long mins = Math.max(1, Duration.between(Instant.now(), f.lockedUntil).toMinutes() + 1);
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,
                "Too many failed attempts. Try again in about " + mins + " minute(s).");
        }

        List<String> hashes = jdbc.queryForList("SELECT password_hash FROM app_users WHERE username = ?", String.class, username);
        boolean ok = encoder.matches(password, hashes.isEmpty() ? dummyHash : hashes.get(0)) && !hashes.isEmpty();
        if (!ok) {
            recordFailure(username);
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, GENERIC);
        }
        failures.remove(username);
        jdbc.update("UPDATE app_users SET last_login_at = ? WHERE username = ?", Timestamp.from(Instant.now()), username);
        JwtService.IssuedToken t = jwt.issue(username);
        return new LoginResponse(t.token(), username, t.expiresAt());
    }

    private void recordFailure(String username) {
        if (failures.size() > 1000) failures.clear();   // bound memory if someone sprays random usernames
        Failures f = failures.computeIfAbsent(username, k -> new Failures());
        synchronized (f) {
            if (f.lockedUntil != null && f.lockedUntil.isBefore(Instant.now())) { f.count = 0; f.lockedUntil = null; }
            if (++f.count >= MAX_FAILURES) f.lockedUntil = Instant.now().plus(LOCK_FOR);
        }
    }

    static String normalise(String username) {
        return username == null ? "" : username.trim().toLowerCase(Locale.ROOT);
    }
}
