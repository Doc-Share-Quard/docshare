package com.docshare.guard.auth;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

record TelegramChallenge(UUID id, UUID user, UUID attempt, long telegramId, int number, Instant expiresAt) {
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Duration TTL = Duration.ofSeconds(120);

    static TelegramChallenge create(UUID user, UUID attempt, long telegramId, Instant now) {
        return new TelegramChallenge(UUID.randomUUID(), user, attempt, telegramId,
                RANDOM.nextInt(10, 100), now.plus(TTL));
    }

    @Override
    public String toString() {
        return "TelegramChallenge[redacted]";
    }
}
