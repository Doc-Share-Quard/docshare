package com.docshare.guard.documents;

import com.docshare.guard.audit.SecurityEvents;
import com.docshare.guard.auth.AuthenticatedUser;
import com.docshare.guard.rebac.AccessGuard;
import com.docshare.guard.rebac.RebacClient;
import com.docshare.guard.rebac.RebacClient.Reference;
import com.docshare.guard.rebac.RebacClient.Relationship;
import com.docshare.guard.rebac.RebacUnavailableException;
import java.security.Principal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;

@RestController
@RequestMapping("/api/v1/objects/{objectType}/{objectId}/access")
public class ObjectAccessController {
    private final AccessGuard access;
    private final RebacClient rebac;
    private final JdbcTemplate jdbc;

    private final SecurityEvents events;

    public ObjectAccessController(AccessGuard access, RebacClient rebac, JdbcTemplate jdbc, SecurityEvents events) {
        this.events = events;
        this.access = access;
        this.rebac = rebac;
        this.jdbc = jdbc;
    }

    @GetMapping
    public AccessView view(Principal principal, @PathVariable String objectType, @PathVariable UUID objectId,
            @RequestParam(required = false) UUID userId) {
        Reference object = managedObject(AuthenticatedUser.id(principal), objectType, objectId);
        try {
            JsonNode relationships = rebac.effectiveAccess(object);
            Map<String, JsonNode> decisions = new LinkedHashMap<>();
            if (userId != null) {
                for (String permission : List.of("read", "edit", "manage")) {
                    decisions.put(permission, rebac.checkDecision(userId, permission, object));
                }
            }
            return new AccessView(relationships, userId, decisions);
        } catch (RebacUnavailableException unavailable) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Access view unavailable");
        }
    }

    @PutMapping("/{relation}/{subjectType}/{subjectId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void grant(Principal principal, @PathVariable String objectType, @PathVariable UUID objectId,
            @PathVariable String relation, @PathVariable String subjectType, @PathVariable UUID subjectId) {
        Relationship tuple = checkedRelationship(principal, objectType, objectId, relation, subjectType, subjectId);
        String checkSubject = subjectType.equals("user")
                ? "SELECT EXISTS (SELECT 1 FROM app.users WHERE id = ?)"
                : "SELECT EXISTS (SELECT 1 FROM app.groups WHERE id = ?)";
        if (!Boolean.TRUE.equals(jdbc.queryForObject(checkSubject, Boolean.class, subjectId))) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Access subject not found");
        }
        try {
            rebac.addRelationship(tuple);
            events.relationship(AuthenticatedUser.id(principal), "ACCESS_GRANTED", tuple);
        } catch (RebacUnavailableException unavailable) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Access change unavailable");
        }
    }

    @DeleteMapping("/{relation}/{subjectType}/{subjectId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void revoke(Principal principal, @PathVariable String objectType, @PathVariable UUID objectId,
            @PathVariable String relation, @PathVariable String subjectType, @PathVariable UUID subjectId) {
        Relationship tuple = checkedRelationship(principal, objectType, objectId, relation, subjectType, subjectId);
        try {
            rebac.removeRelationship(tuple);
            events.relationship(AuthenticatedUser.id(principal), "ACCESS_REVOKED", tuple);
        } catch (RebacUnavailableException unavailable) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Access change unavailable");
        }
    }

    private Relationship checkedRelationship(Principal principal, String objectType, UUID objectId,
            String relation, String subjectType, UUID subjectId) {
        UUID actor = AuthenticatedUser.id(principal);
        if ((!relation.equals("viewer") && !relation.equals("editor"))
                || (!subjectType.equals("user") && !subjectType.equals("group"))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid access relationship");
        }
        return new Relationship(managedObject(actor, objectType, objectId), relation,
                new Reference(subjectType, subjectId));
    }

    private Reference managedObject(UUID actor, String objectType, UUID objectId) {
        if (!objectType.equals("folder") && !objectType.equals("document")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid access object");
        }
        Reference object = new Reference(objectType, objectId);
        access.require(actor, "manage", object);
        Boolean exists = jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM app.storage_objects
                WHERE id = ? AND object_type = ? AND deleted_at IS NULL)
                """, Boolean.class, objectId, objectType.toUpperCase(Locale.ROOT));
        if (!Boolean.TRUE.equals(exists)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Object not found");
        }
        return object;
    }

    public record AccessView(JsonNode relationships, UUID userId, Map<String, JsonNode> decisions) {}
}
