package com.docshare.guard.auth;

import com.docshare.guard.audit.SecurityEvents;
import java.time.Clock;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class LoginLimiterTest {
    private final SecurityEvents events = mock(SecurityEvents.class);
    private final Clock clock = mock(Clock.class);
    private final LoginLimiter limiter = new LoginLimiter(events, clock);

    @Test
    void enforcesSlidingWindowPerAddress() {
        when(clock.millis()).thenReturn(0L);
        for (int i = 0; i < 10; i++) {
            limiter.check("192.0.2.1");
        }
        when(clock.millis()).thenReturn(59_999L);
        assertEquals(429, assertThrows(ResponseStatusException.class,
                () -> limiter.check("192.0.2.1")).getStatusCode().value());
        verify(events).record(null, "LOGIN", "RATE_LIMITED", null, null, "IP_LIMIT");
        limiter.check("192.0.2.2");
        when(clock.millis()).thenReturn(60_000L);
        limiter.check("192.0.2.1");
    }

    @Test
    void concurrentRequestsShareTheLimit() {
        long accepted = IntStream.range(0, 30).parallel().filter(i -> {
            try {
                limiter.check("192.0.2.1");
                return true;
            } catch (ResponseStatusException denied) {
                assertEquals(429, denied.getStatusCode().value());
                return false;
            }
        }).count();
        assertEquals(10, accepted);
    }
}
