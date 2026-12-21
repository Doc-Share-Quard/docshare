package com.docshare.guard.auth;

import com.docshare.guard.audit.SecurityEvents;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.mockito.Mockito.*;

class LoginAttemptsTest {
    @Test
    void linksReasonToAttemptEvenForUnknownLogin() {
        var jdbc = mock(JdbcTemplate.class);
        var events = mock(SecurityEvents.class);
        var attempts = new LoginAttempts(jdbc, events);
        attempts.failed(null, "unknown", "192.0.2.1", "BAD_CREDENTIALS");
        var id = ArgumentCaptor.forClass(UUID.class);
        verify(jdbc).update(contains("sha256"), id.capture(), isNull(), eq("unknown"), eq("192.0.2.1"));
        verify(events).record(null, "LOGIN", "FAILURE", "login_attempt", id.getValue(), "BAD_CREDENTIALS");
    }
}
