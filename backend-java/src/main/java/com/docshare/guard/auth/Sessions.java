package com.docshare.guard.auth;

import com.docshare.guard.audit.SecurityEvents;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
class Sessions {
    static final Duration LIFETIME = Duration.ofDays(30);
    private final JdbcTemplate jdbc;
    private final AccessTokens access;
    private final SecurityEvents events;

    Sessions(JdbcTemplate jdbc, AccessTokens access, SecurityEvents events) {
        this.jdbc = jdbc;
        this.access = access;
        this.events = events;
    }

    @Transactional
    public Tokens start(UUID user) {
        UUID id = UUID.randomUUID();
        int created = jdbc.update("""
                INSERT INTO app.sessions (id, user_id, expires_at)
                SELECT ?, id, ? FROM app.users WHERE id = ? AND status = 'ACTIVE' FOR SHARE
                """, id, OffsetDateTime.now(ZoneOffset.UTC).plus(LIFETIME), user);
        if (created != 1) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        return issue(user, id);
    }

    boolean active(AccessTokens.Identity identity) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM app.sessions s JOIN app.users u ON u.id = s.user_id
                    WHERE s.id = ? AND s.user_id = ? AND s.revoked_at IS NULL
                    AND s.expires_at > clock_timestamp() AND u.status = 'ACTIVE')
                """, Boolean.class, identity.session(), identity.user()));
    }

    @Transactional
    public void logout(String raw) {
        if (raw == null || raw.length() != 43) {
            return;
        }
        jdbc.query("""
                UPDATE app.sessions SET revoked_at = clock_timestamp()
                WHERE id = (SELECT session_id FROM app.refresh_tokens WHERE token_hash = ?)
                    AND revoked_at IS NULL RETURNING user_id, id
                """, row -> {
            events.record(row.getObject("user_id", UUID.class), "LOGOUT", "SUCCESS",
                    "session", row.getObject("id", UUID.class));
        }, OpaqueTokens.hash(raw));
    }

    @Transactional
    public Optional<Tokens> rotate(String raw) {
        if (raw == null || raw.length() != 43) {
            return Optional.empty();
        }
        byte[] hash = OpaqueTokens.hash(raw);
        var rows = jdbc.query("""
                SELECT s.id, s.user_id, t.used_at IS NOT NULL AS reused
                FROM app.refresh_tokens t JOIN app.sessions s ON s.id = t.session_id
                JOIN app.users u ON u.id = s.user_id
                WHERE t.token_hash = ? AND s.revoked_at IS NULL AND s.expires_at > clock_timestamp()
                    AND u.status = 'ACTIVE' FOR UPDATE OF s, t
                """, (row, index) -> new TokenRow(row.getObject("id", UUID.class),
                row.getObject("user_id", UUID.class), row.getBoolean("reused")), hash);
        if (rows.isEmpty()) {
            return Optional.empty();
        }
        TokenRow row = rows.getFirst();
        if (row.reused()) {
            jdbc.update("UPDATE app.sessions SET revoked_at = now() WHERE id = ?", row.session());
            events.record(row.user(), "REFRESH_REUSE", "DENIED", "session", row.session());
            // Return normally so the revocation commits before the controller sends 401.
            return Optional.empty();
        }
        jdbc.update("UPDATE app.refresh_tokens SET used_at = now() WHERE token_hash = ?", hash);
        return Optional.of(issue(row.user(), row.session()));
    }

    private Tokens issue(UUID user, UUID session) {
        String refresh = OpaqueTokens.generate();
        jdbc.update("INSERT INTO app.refresh_tokens (token_hash, session_id) VALUES (?, ?)",
                OpaqueTokens.hash(refresh), session);
        return new Tokens(access.issue(user, session, Instant.now()), refresh);
    }

    private record TokenRow(UUID session, UUID user, boolean reused) {}

    record Tokens(String access, String refresh) {
        @Override
        public String toString() {
            return "Tokens[redacted]";
        }
    }
}
