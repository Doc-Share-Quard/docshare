package com.docshare.guard.auth;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TelegramChallengeTest {
    private final Instant start = Instant.parse("2026-01-01T10:00:00Z");
    private final UUID user = UUID.randomUUID();
    private final UUID attempt = UUID.randomUUID();
    private final TelegramChallenge challenge = TelegramChallenge.create(user, attempt, 42, start);

    @Test
    void bindsNumberToOneAttempt() {
        assertEquals(user, challenge.user());
        assertEquals(attempt, challenge.attempt());
        assertEquals(42, challenge.telegramId());
        assertTrue(challenge.number() >= 10 && challenge.number() < 100);
        assertEquals(start.plusSeconds(120), challenge.expiresAt());
        assertNotEquals(challenge.id(), TelegramChallenge.create(user, attempt, 42, start).id());
    }
}
