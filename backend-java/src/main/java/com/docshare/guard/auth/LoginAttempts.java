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
                INSERT INTO app.login_attempts (id, user_id, login_identifier_hash, source_ip, succeeded, reason)
                VALUES (?, ?, encode(sha256(convert_to(lower(?), 'UTF8')), 'hex'), ?::inet, false, ?)
                """, id, user, login, ip, reason);
        events.record(user, "LOGIN", "FAILURE", "login_attempt", id, reason);
    }

    boolean knownIp(UUID user, String ip) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM app.login_attempts WHERE user_id = ? AND succeeded
                    AND source_ip = ?::inet AND attempted_at >= now() - interval '90 days')
                """, Boolean.class, user, ip));
    }

    boolean knownDevice(UUID user, BrowserDevice device) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM app.login_attempts WHERE user_id = ? AND succeeded
                    AND device_key_hash = encode(sha256(convert_to(?, 'UTF8')), 'hex'))
                """, Boolean.class, user, device.key()));
    }

    UUID begin(UUID user, String ip, BrowserDevice device) {
        UUID id = UUID.randomUUID();
        int rows = jdbc.update("""
                INSERT INTO app.login_attempts
                    (id, user_id, login_identifier_hash, source_ip, device_key_hash, reason)
                SELECT ?, id, encode(sha256(convert_to(lower(username), 'UTF8')), 'hex'), ?::inet,
                       encode(sha256(convert_to(?, 'UTF8')), 'hex'), 'PENDING'
                FROM app.users WHERE id = ? AND status = 'ACTIVE'
                """, id, ip, device.key(), user);
        if (rows != 1) {
            throw new IllegalStateException("Active account required");
        }
        return id;
    }

    @Transactional
    public void finish(UUID user, UUID id, boolean success, String reason) {
        int rows = jdbc.update("""
                UPDATE app.login_attempts SET succeeded = ?, reason = ?
                WHERE id = ? AND user_id = ? AND reason = 'PENDING'
                """, success, reason, id, user);
        if (rows != 1) {
            throw new IllegalStateException("Attempt already closed");
        }
        events.record(user, "LOGIN", success ? "SUCCESS" : "FAILURE", "login_attempt", id, reason);
    }

    int recentFailures(UUID user) {
        return jdbc.queryForObject("""
                SELECT count(*) FROM app.login_attempts
                WHERE user_id = ? AND NOT succeeded AND reason IS DISTINCT FROM 'PENDING'
                    AND attempted_at >= now() - interval '10 minutes'
                """, Integer.class, user);
    }
}
