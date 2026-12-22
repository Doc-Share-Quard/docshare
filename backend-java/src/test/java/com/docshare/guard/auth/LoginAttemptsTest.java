package com.docshare.guard.auth;

import com.docshare.guard.audit.SecurityEvents;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class LoginAttemptsTest {
    @Test
    void recognizesOnlyRecentSuccessfulIpForThisUser() {
        var jdbc = mock(JdbcTemplate.class);
        var attempts = new LoginAttempts(jdbc, mock(SecurityEvents.class));
        UUID user = UUID.randomUUID();
        when(jdbc.queryForObject(contains("AND succeeded"), eq(Boolean.class), eq(user), eq("::1")))
                .thenReturn(true);
        assertTrue(attempts.knownIp(user, "::1"));
        assertFalse(attempts.knownIp(UUID.randomUUID(), "::1"));
        verify(jdbc).queryForObject(contains("interval '90 days'"), eq(Boolean.class), eq(user), eq("::1"));
    }

    @Test
    void linksReasonToAttemptEvenForUnknownLogin() {
        var jdbc = mock(JdbcTemplate.class);
        var events = mock(SecurityEvents.class);
        var attempts = new LoginAttempts(jdbc, events);
        attempts.failed(null, "unknown", "192.0.2.1", "BAD_CREDENTIALS");
        var id = ArgumentCaptor.forClass(UUID.class);
        verify(jdbc).update(contains("sha256"), id.capture(), isNull(), eq("unknown"), eq("192.0.2.1"),
                eq("BAD_CREDENTIALS"));
        verify(events).record(null, "LOGIN", "FAILURE", "login_attempt", id.getValue(), "BAD_CREDENTIALS");
    }
}
