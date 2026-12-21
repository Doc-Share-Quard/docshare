package com.docshare.guard.documents;

import com.docshare.guard.auth.AuthenticatedUser;
import com.docshare.guard.rebac.AccessGuard;
import com.docshare.guard.rebac.RebacClient;
import com.docshare.guard.rebac.RebacClient.Reference;
import com.docshare.guard.rebac.RebacClient.Relationship;
import com.docshare.guard.rebac.RebacUnavailableException;
import java.security.Principal;
import java.util.Locale;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/objects/{objectType}/{objectId}/access")
public class ObjectAccessController {
    private final AccessGuard access;
    private final RebacClient rebac;
    private final JdbcTemplate jdbc;

    public ObjectAccessController(AccessGuard access, RebacClient rebac, JdbcTemplate jdbc) {
        this.access = access;
        this.rebac = rebac;
        this.jdbc = jdbc;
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
        } catch (RebacUnavailableException unavailable) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Access change unavailable");
        }
    }

    private Relationship checkedRelationship(Principal principal, String objectType, UUID objectId,
            String relation, String subjectType, UUID subjectId) {
        UUID actor = AuthenticatedUser.id(principal);
        if ((!objectType.equals("folder") && !objectType.equals("document"))
                || (!relation.equals("viewer") && !relation.equals("editor"))
                || (!subjectType.equals("user") && !subjectType.equals("group"))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid access relationship");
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
        return new Relationship(object, relation, new Reference(subjectType, subjectId));
    }
}
