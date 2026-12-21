package com.docshare.guard.auth;

import com.docshare.guard.audit.SecurityEvents;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
class LoginAttempts {
    private final JdbcTemplate jdbc;
    private final SecurityEvents events;

    LoginAttempts(JdbcTemplate jdbc, SecurityEvents events) {
        this.jdbc = jdbc;
        this.events = events;
    }

    // A denied login must survive rollback of the request transaction.
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void failed(UUID user, String login, String ip, String reason) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO app.login_attempts (id, user_id, login_identifier_hash, source_ip, succeeded)
                VALUES (?, ?, encode(sha256(convert_to(lower(?), 'UTF8')), 'hex'), ?::inet, false)
                """, id, user, login, ip);
        events.record(user, "LOGIN", "FAILURE", "login_attempt", id, reason);
    }

    int recentFailures(UUID user) {
        return jdbc.queryForObject("""
                SELECT count(*) FROM app.login_attempts
                WHERE user_id = ? AND NOT succeeded AND attempted_at >= now() - interval '10 minutes'
                """, Integer.class, user);
    }
}
