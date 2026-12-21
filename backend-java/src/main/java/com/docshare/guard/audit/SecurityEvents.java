package com.docshare.guard.audit;

import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class SecurityEvents {
    private final JdbcTemplate jdbc;

    public SecurityEvents(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void record(UUID actor, String type, String outcome, String targetType, UUID targetId, String... reasons) {
        record(actor, type, outcome, targetType, targetId, null, reasons);
    }

    public void record(UUID actor, String type, String outcome, String targetType, UUID targetId,
            Integer score, String[] reasons) {
        jdbc.update("""
                INSERT INTO app.security_events
                    (actor_user_id, event_type, outcome, target_type, target_id, risk_score, reason_codes)
                VALUES (?, ?, ?, ?, ?, ?, string_to_array(?, ','))
                """, actor, type, outcome, targetType, targetId, score, String.join(",", reasons));
    }
}
