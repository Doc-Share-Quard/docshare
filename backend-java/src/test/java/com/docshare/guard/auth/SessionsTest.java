package com.docshare.guard.auth;

import com.docshare.guard.audit.SecurityEvents;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SessionsTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final AccessTokens access = new AccessTokens("");
    private final Sessions sessions = new Sessions(jdbc, access, mock(SecurityEvents.class));

    @Test
    void persistsOnlyHashBoundToJwtSession() {
        UUID user = UUID.randomUUID();
        when(jdbc.update(contains("INSERT INTO app.sessions"), any(Object[].class))).thenReturn(1);
        var pair = sessions.start(user);
        var identity = access.verify(pair.access());
        assertEquals(user, identity.user());
        assertEquals(43, pair.refresh().length());
        verify(jdbc).update(contains("INSERT INTO app.refresh_tokens"),
                eq(OpaqueTokens.hash(pair.refresh())), eq(identity.session()));
        assertFalse(pair.toString().contains(pair.refresh()));
    }

    @Test
    void cannotIssueAfterAccountWasDisabled() {
        assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> sessions.start(UUID.randomUUID()));
        verify(jdbc, never()).update(contains("INSERT INTO app.refresh_tokens"), any(Object[].class));
    }

    @Test
    void malformedRefreshCannotCreateSession() {
        assertTrue(sessions.rotate(null).isEmpty());
        assertTrue(sessions.rotate("invalid").isEmpty());
        verifyNoInteractions(jdbc);
    }
}
