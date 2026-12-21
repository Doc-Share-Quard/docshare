package com.docshare.guard.groups;

import com.docshare.guard.audit.SecurityEvents;
import com.docshare.guard.rebac.RebacClient;
import com.docshare.guard.rebac.RebacClient.Reference;
import com.docshare.guard.rebac.RebacClient.Relationship;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class GroupServiceTest {
    private final UUID user = UUID.randomUUID();
    private final UUID group = UUID.randomUUID();
    private final UUID member = UUID.randomUUID();
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final RebacClient rebac = mock(RebacClient.class);
    private final SecurityEvents events = mock(SecurityEvents.class);
    private final GroupService groups = new GroupService(jdbc, rebac, events);

    @Test
    void onlyGroupOwnerCanChangeMembership() {
        when(jdbc.queryForObject(contains("app.groups"), eq(Boolean.class), eq(group), eq(user)))
                .thenReturn(false);
        assertEquals(HttpStatus.NOT_FOUND,
                assertThrows(ResponseStatusException.class, () -> groups.removeMember(user, group, member))
                        .getStatusCode());
        verifyNoInteractions(rebac);
    }

    @Test
    void ownerRevokesMembershipThroughGo() {
        when(jdbc.queryForObject(contains("app.groups"), eq(Boolean.class), eq(group), eq(user)))
                .thenReturn(true);
        groups.removeMember(user, group, member);
        verify(events).relationship(user, "MEMBER_REMOVED", new Relationship(
                new Reference("group", group), "member", new Reference("user", member)));
        verify(rebac).removeRelationship(new Relationship(
                new Reference("group", group), "member", new Reference("user", member)));
    }
}
