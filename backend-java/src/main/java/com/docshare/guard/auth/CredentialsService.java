package com.docshare.guard.auth;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
class CredentialsService {
    private final JdbcTemplate jdbc;
    private final PasswordEncoder passwords;
    private final LoginAttempts attempts;
    private final String dummyHash;

    private final LoginLimiter limiter;

    CredentialsService(JdbcTemplate jdbc, PasswordEncoder passwords, LoginAttempts attempts, LoginLimiter limiter) {
        this.limiter = limiter;
        this.jdbc = jdbc;
        this.passwords = passwords;
        this.attempts = attempts;
        this.dummyHash = passwords.encode(UUID.randomUUID().toString());
    }

    UUID verify(String username, String password, String ip) {
        limiter.check(ip);
        String login = username == null ? "" : username.strip();
        if (login.length() > 80 || login.indexOf(0) >= 0) {
            login = "";
        }
        Account account = login.isBlank() ? null : jdbc.query("""
                SELECT id, password_hash, status FROM app.users WHERE lower(username) = lower(?)
                """, (row, index) -> new Account(row.getObject("id", UUID.class),
                row.getString("password_hash"), "ACTIVE".equals(row.getString("status"))), login)
                .stream().findFirst().orElse(null);

        // Unknown accounts still incur the bcrypt verification cost.
        boolean valid = password != null && !password.isBlank() && password.indexOf(0) < 0
                && password.getBytes(StandardCharsets.UTF_8).length <= 72
                && passwords.matches(password, account == null ? dummyHash : account.hash());
        if (!valid || account == null || !account.active()) {
            attempts.failed(account == null ? null : account.id(), login, ip, "BAD_CREDENTIALS");
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid credentials");
        }
        return account.id();
    }

    record Account(UUID id, String hash, boolean active) {}
}
