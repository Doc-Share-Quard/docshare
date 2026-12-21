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

    private record Pending(TelegramChallenge challenge, String state) {}
}
