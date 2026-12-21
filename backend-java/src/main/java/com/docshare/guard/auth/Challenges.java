package com.docshare.guard.auth;

import com.docshare.guard.audit.SecurityEvents;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class Challenges {
    private final JdbcTemplate jdbc;
    private final LoginAttempts attempts;
    private final SecurityEvents events;

    Challenges(JdbcTemplate jdbc, LoginAttempts attempts, SecurityEvents events) {
        this.jdbc = jdbc;
        this.attempts = attempts;
        this.events = events;
    }

    @Transactional
    public TelegramChallenge create(UUID user, UUID attempt, long telegramId, String browser) {
        var challenge = TelegramChallenge.create(user, attempt, telegramId, Instant.now());
        jdbc.update("""
                INSERT INTO app.login_challenges
                    (id, attempt_id, telegram_id, control_number, browser_hash, expires_at)
                VALUES (?, ?, ?, ?, ?, ?)
                """, challenge.id(), attempt, telegramId, challenge.number(), OpaqueTokens.hash(browser),
                OffsetDateTime.ofInstant(challenge.expiresAt(), ZoneOffset.UTC));
        events.record(user, "CHALLENGE", "PENDING", "challenge", challenge.id());
        return challenge;
    }

    // The browser may stop polling before the deadline. Close those attempts before scoring again.
    @Transactional
    public void expireAbandoned(UUID user) {
        jdbc.query("""
                UPDATE app.login_challenges c SET state = 'EXPIRED'
                FROM app.login_attempts a
                WHERE a.id = c.attempt_id AND a.user_id = ? AND a.reason = 'PENDING'
                    AND c.state IN ('PENDING','CONFIRMED') AND c.expires_at <= clock_timestamp()
                RETURNING c.id, c.attempt_id
                """, row -> {
            attempts.finish(user, row.getObject(2, UUID.class), false, "EXPIRED");
            events.record(user, "CHALLENGE", "EXPIRED", "challenge", row.getObject(1, UUID.class));
        }, user);
    }

    @Transactional
    public void answer(UUID id, long sender, int selection) {
        var rows = jdbc.query("""
                SELECT a.user_id, c.attempt_id, c.telegram_id, c.control_number, c.expires_at, c.state
                FROM app.login_challenges c JOIN app.login_attempts a ON a.id = c.attempt_id
                WHERE c.id = ? FOR UPDATE OF c
                """, (row, i) -> new Pending(new TelegramChallenge(id, row.getObject(1, UUID.class),
                row.getObject(2, UUID.class), row.getLong(3), row.getInt(4),
                row.getObject(5, OffsetDateTime.class).toInstant()), row.getString(6)), id);
        if (rows.isEmpty()) {
            return;
        }
        var pending = rows.getFirst();
        var challenge = pending.challenge();
        var answer = challenge.evaluate(id, sender, selection, Instant.now());
        if (answer == TelegramChallenge.Answer.FOREIGN) {
            events.record(null, "CHALLENGE", "FOREIGN", "challenge", id);
            return;
        }
        if ("CONFIRMED".equals(pending.state())) {
            close(challenge, "REPLAY");
        } else if ("PENDING".equals(pending.state())) {
            close(challenge, answer.name());
        } else {
            events.record(challenge.user(), "CHALLENGE", "REPLAY", "challenge", id);
        }
    }

    @Transactional
    public void undelivered(TelegramChallenge challenge) {
        close(challenge, "UNDELIVERED");
    }

    private void close(TelegramChallenge challenge, String outcome) {
        int changed = jdbc.update("""
                UPDATE app.login_challenges SET state = ? WHERE id = ? AND state IN ('PENDING','CONFIRMED')
                """, outcome, challenge.id());
        if (changed == 1) {
            if (!"CONFIRMED".equals(outcome)) {
                attempts.finish(challenge.user(), challenge.attempt(), false, outcome);
            }
            events.record(challenge.user(), "CHALLENGE", outcome, "challenge", challenge.id());
        }
    }

    // Called inside the same transaction as session issuance.
    Completion consume(String browser, BrowserDevice device) {
        var matches = jdbc.query("""
                SELECT c.id, a.user_id, c.attempt_id, c.telegram_id, c.control_number, c.expires_at, c.state
                FROM app.login_challenges c JOIN app.login_attempts a ON a.id = c.attempt_id
                JOIN app.telegram_bindings b ON b.user_id = a.user_id AND b.telegram_id = c.telegram_id
                WHERE c.browser_hash = ? AND a.device_key_hash = encode(sha256(convert_to(?, 'UTF8')), 'hex')
                    AND c.state IN ('PENDING','CONFIRMED') FOR UPDATE OF c
                """, (row, i) -> new Pending(new TelegramChallenge(row.getObject(1, UUID.class),
                row.getObject(2, UUID.class), row.getObject(3, UUID.class), row.getLong(4), row.getInt(5),
                row.getObject(6, OffsetDateTime.class).toInstant()), row.getString(7)),
                OpaqueTokens.hash(browser), device.key());
        if (matches.isEmpty()) {
            return new Completion("DENIED", null);
        }
        var pending = matches.getFirst();
        var challenge = pending.challenge();
        if (!Instant.now().isBefore(challenge.expiresAt())) {
            close(challenge, "EXPIRED");
            return new Completion("EXPIRED", null);
        }
        if ("PENDING".equals(pending.state())) {
            return new Completion("PENDING", null);
        }
        jdbc.update("UPDATE app.login_challenges SET state = 'CONSUMED' WHERE id = ?", challenge.id());
        events.record(challenge.user(), "CHALLENGE", "CONSUMED", "challenge", challenge.id());
        return new Completion("CONFIRMED", challenge);
    }

    record Completion(String state, TelegramChallenge challenge) {}

    private record Pending(TelegramChallenge challenge, String state) {}
}
