package com.docshare.guard.auth;

import com.docshare.guard.audit.SecurityEvents;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
class TelegramBindings {
    static final String COOKIE = "docshare_onboarding";
    private final JdbcTemplate jdbc;
    private final SecurityEvents events;

    TelegramBindings(JdbcTemplate jdbc, SecurityEvents events) {
        this.jdbc = jdbc;
        this.events = events;
    }

    String link(String onboarding) {
        String token = OpaqueTokens.generate();
        if (onboarding == null || onboarding.length() != 43 || jdbc.update("""
                UPDATE app.telegram_bindings SET link_hash = ? WHERE onboarding_hash = ?
                    AND telegram_id IS NULL AND expires_at > clock_timestamp()
                """, OpaqueTokens.hash(token), OpaqueTokens.hash(onboarding)) != 1) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        return token;
    }

    @Transactional
    public boolean bind(String token, long telegramId) {
        if (telegramId <= 0 || !token.matches("[A-Za-z0-9_-]{43}")) {
            return false;
        }
        var users = jdbc.query("""
                UPDATE app.telegram_bindings SET telegram_id = ?, onboarding_hash = NULL, link_hash = NULL
                WHERE link_hash = ? AND telegram_id IS NULL AND expires_at > clock_timestamp()
                RETURNING user_id
                """, (row, i) -> row.getObject(1, UUID.class), telegramId, OpaqueTokens.hash(token));
        if (users.isEmpty()) {
            return false;
        }
        events.record(users.getFirst(), "TELEGRAM_BIND", "SUCCESS", "user", users.getFirst());
        return true;
    }

    Long find(UUID user) {
        return jdbc.query("SELECT telegram_id FROM app.telegram_bindings WHERE user_id = ? AND telegram_id IS NOT NULL",
                (row, i) -> row.getLong(1), user).stream().findFirst().orElse(null);
    }
}
