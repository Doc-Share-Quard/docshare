package com.docshare.guard.auth;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CredentialsServiceTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final LoginAttempts attempts = mock(LoginAttempts.class);
    private final PasswordConfig config = new PasswordConfig();
    private final LoginLimiter limiter = mock(LoginLimiter.class);
    private final CredentialsService service = new CredentialsService(jdbc, config.passwordEncoder(), attempts, limiter);
    private final UUID user = UUID.randomUUID();
    private final String input = UUID.randomUUID().toString();
    private static final String IP = "192.0.2.1";

    private void account(boolean active) {
        when(jdbc.query(anyString(), org.mockito.ArgumentMatchers.<RowMapper<CredentialsService.Account>>any(), eq("user")))
                .thenReturn(List.of(new CredentialsService.Account(user, config.passwordEncoder().encode(input), active)));
    }

    @Test
    void acceptsActiveAccount() {
        account(true);
        assertEquals(user, service.verify("user", input, IP));
        verify(limiter).check(IP);
        verifyNoInteractions(attempts);
    }

    @Test
    void rejectsUnknownAndIncorrectCredentialsIdentically() {
        account(true);
        var unknown = assertThrows(ResponseStatusException.class, () -> service.verify("absent", input, IP));
        var wrong = assertThrows(ResponseStatusException.class, () -> service.verify("user", "wrong", IP));
        assertEquals(401, unknown.getStatusCode().value());
        assertEquals(unknown.getMessage(), wrong.getMessage());
        verify(attempts).failed(null, "absent", IP, "BAD_CREDENTIALS");
        verify(attempts).failed(user, "user", IP, "BAD_CREDENTIALS");
    }

    @Test
    void rejectsDisabledAccountAndLongInput() {
        account(false);
        assertThrows(ResponseStatusException.class, () -> service.verify("user", input, IP));
        assertThrows(ResponseStatusException.class, () -> service.verify("user", "я".repeat(37), IP));
        verify(attempts, times(2)).failed(user, "user", IP, "BAD_CREDENTIALS");
    }
}
