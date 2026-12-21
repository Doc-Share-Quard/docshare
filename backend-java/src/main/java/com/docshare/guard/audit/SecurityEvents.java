package com.docshare.guard.audit;

import com.docshare.guard.rebac.RebacClient.Relationship;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class SecurityEvents {
    private final JdbcTemplate jdbc;

    public SecurityEvents(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void relationship(UUID actor, String type, Relationship change) {
        jdbc.update("""
                INSERT INTO app.security_events (actor_user_id, event_type, outcome, target_type, target_id, details)
                VALUES (?, ?, 'SUCCESS', ?, ?, jsonb_build_object('relation', ?::text,
                    'subjectType', ?::text, 'subjectId', ?::uuid))
                """, actor, type, change.object().type(), change.object().id(), change.relation(),
                change.subject().type(), change.subject().id());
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
