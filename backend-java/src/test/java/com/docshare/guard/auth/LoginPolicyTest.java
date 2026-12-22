package com.docshare.guard.auth;

import com.docshare.guard.audit.SecurityEvents;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class LoginPolicyTest {
    private final SecurityEvents events = mock(SecurityEvents.class);
    private final TelegramSender telegram = mock(TelegramSender.class);
    private final LoginPolicy policy = new LoginPolicy(telegram, events);
    private final UUID user = UUID.randomUUID();
    private final UUID attempt = UUID.randomUUID();

    @Test
    void blocksEvenIfNotificationFails() {
        doThrow(new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE)).when(telegram).notifyBlocked(42);
        var error = assertThrows(ResponseStatusException.class,
                () -> policy.rejectBlocked(user, attempt, RiskEngine.Decision.BLOCK, 42L));
        assertEquals(HttpStatus.FORBIDDEN, error.getStatusCode());
        verify(events).record(user, "LOGIN_BLOCKED", "DENIED", "login_attempt", attempt, "HIGH_RISK");
        verify(events).record(user, "TELEGRAM_NOTIFICATION", "FAILURE", "login_attempt", attempt);
    }

    @Test
    void challengeRequiresBoundAccount() {
        assertThrows(ResponseStatusException.class, () -> policy.requireBinding(user, attempt, null));
        verify(events).record(user, "LOGIN_BLOCKED", "DENIED", "login_attempt", attempt, "MISSING_TELEGRAM");
        assertEquals(42L, policy.requireBinding(user, attempt, 42L));
        verifyNoInteractions(telegram);
    }

    @Test
    void blocksWithoutTelegram() {
        assertThrows(ResponseStatusException.class,
                () -> policy.rejectBlocked(user, attempt, RiskEngine.Decision.BLOCK, null));
        verifyNoInteractions(telegram);
    }
}
