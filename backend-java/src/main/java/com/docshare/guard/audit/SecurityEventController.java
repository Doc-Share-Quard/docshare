package com.docshare.guard.audit;

import jakarta.servlet.http.HttpServletRequest;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/admin/security-events")
public class SecurityEventController {
    private final NamedParameterJdbcTemplate jdbc;

    public SecurityEventController(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping
    public List<Event> list(HttpServletRequest request,
            @RequestParam(required = false) String type,
            @RequestParam(required = false) OffsetDateTime from,
            @RequestParam(required = false) OffsetDateTime before,
            @RequestParam(defaultValue = "50") int limit,
            @RequestParam(defaultValue = "0") int offset) {
        if (request.getUserPrincipal() == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
        if (!request.isUserInRole("SECURITY_ADMIN")) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        if (limit < 1 || limit > 100 || offset < 0 || (from != null && before != null && !from.isBefore(before))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid event filter");
        }

        var filters = new MapSqlParameterSource(Map.of("limit", limit, "offset", offset));
        filters.addValue("type", type).addValue("from", from).addValue("before", before);
        return jdbc.query("""
                SELECT id, actor_user_id, event_type, outcome, target_type, target_id, risk_score,
                       reason_codes, created_at
                FROM app.security_events
                WHERE (CAST(:type AS text) IS NULL OR event_type = :type)
                  AND (CAST(:from AS timestamptz) IS NULL OR created_at >= :from)
                  AND (CAST(:before AS timestamptz) IS NULL OR created_at < :before)
                ORDER BY created_at DESC, id DESC
                LIMIT :limit OFFSET :offset
                """, filters, (row, index) -> new Event(
                row.getObject("id", UUID.class), row.getObject("actor_user_id", UUID.class),
                row.getString("event_type"), row.getString("outcome"), row.getString("target_type"),
                row.getObject("target_id", UUID.class), row.getObject("risk_score", Integer.class),
                row.getObject("created_at", OffsetDateTime.class),
                (String[]) row.getArray("reason_codes").getArray()));
    }

    public record Event(UUID id, UUID actorId, String type, String outcome, String targetType, UUID targetId,
            Integer riskScore, OffsetDateTime createdAt, String[] reasonCodes) {}
}
