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
    void checksSenderAndChallengeBeforeAnswer() {
        int answer = challenge.number();
        assertEquals(TelegramChallenge.Answer.FOREIGN, challenge.evaluate(challenge.id(), 99, answer, start));
        assertEquals(TelegramChallenge.Answer.FOREIGN, challenge.evaluate(UUID.randomUUID(), 42, answer, start));
        assertEquals(TelegramChallenge.Answer.REJECTED, challenge.evaluate(challenge.id(), 42, answer + 1, start));
        assertEquals(TelegramChallenge.Answer.EXPIRED,
                challenge.evaluate(challenge.id(), 42, answer, start.plusSeconds(120)));
        assertEquals(TelegramChallenge.Answer.CONFIRMED,
                challenge.evaluate(challenge.id(), 42, answer, start.plusSeconds(119)));
    }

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
