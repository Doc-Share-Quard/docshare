package com.docshare.guard.groups;

import com.docshare.guard.audit.SecurityEvents;
import com.docshare.guard.rebac.RebacClient;
import com.docshare.guard.rebac.RebacClient.Reference;
import com.docshare.guard.rebac.RebacClient.Relationship;
import com.docshare.guard.rebac.RebacUnavailableException;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class GroupService {
    private final JdbcTemplate jdbc;
    private final RebacClient rebac;

    private final SecurityEvents events;

    public GroupService(JdbcTemplate jdbc, RebacClient rebac, SecurityEvents events) {
        this.events = events;
        this.jdbc = jdbc;
        this.rebac = rebac;
    }

    public Group create(UUID actor, String suppliedName) {
        String name = checkedName(suppliedName);
        UUID groupId = UUID.randomUUID();
        try {
            jdbc.update("INSERT INTO app.groups (id, name, created_by) VALUES (?, ?, ?)", groupId, name, actor);
        } catch (DuplicateKeyException duplicate) {
            throw groupNameConflict();
        }
        return new Group(groupId, name);
    }

    public Group rename(UUID actor, UUID groupId, String suppliedName) {
        String name = checkedName(suppliedName);
        try {
            int rows = jdbc.update("""
                    UPDATE app.groups SET name = ?, updated_at = now()
                    WHERE id = ? AND created_by = ?
                    """, name, groupId, actor);
            if (rows == 0) {
                throw groupNotFound();
            }
        } catch (DuplicateKeyException duplicate) {
            throw groupNameConflict();
        }
        return new Group(groupId, name);
    }

    public void addMember(UUID actor, UUID groupId, UUID memberId) {
        Relationship membership = membershipForOwner(actor, groupId, memberId);
        Boolean exists = jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM app.users WHERE id = ?)",
                Boolean.class, memberId);
        if (!Boolean.TRUE.equals(exists)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found");
        }
        try {
            rebac.addRelationship(membership);
            events.relationship(actor, "MEMBER_ADDED", membership);
        } catch (RebacUnavailableException unavailable) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Group access service unavailable");
        }
    }

    public void removeMember(UUID actor, UUID groupId, UUID memberId) {
        Relationship membership = membershipForOwner(actor, groupId, memberId);
        try {
            rebac.removeRelationship(membership);
            events.relationship(actor, "MEMBER_REMOVED", membership);
        } catch (RebacUnavailableException unavailable) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Group access service unavailable");
        }
    }

    private Relationship membershipForOwner(UUID actor, UUID groupId, UUID memberId) {
        Boolean owner = jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM app.groups WHERE id = ? AND created_by = ?)
                """, Boolean.class, groupId, actor);
        if (!Boolean.TRUE.equals(owner)) {
            throw groupNotFound();
        }
        return new Relationship(new Reference("group", groupId), "member", new Reference("user", memberId));
    }

    private String checkedName(String suppliedName) {
        String name = suppliedName == null ? "" : suppliedName.strip();
        if (name.isEmpty() || name.length() > 120) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Group name must contain 1 to 120 characters");
        }
        return name;
    }

    private ResponseStatusException groupNotFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Group not found");
    }

    private ResponseStatusException groupNameConflict() {
        return new ResponseStatusException(HttpStatus.CONFLICT, "Group name already exists");
    }

    public record Group(UUID id, String name) {}
}
