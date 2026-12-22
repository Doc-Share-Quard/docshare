package com.docshare.guard.auth;

import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.junit.jupiter.api.Assertions.*;

class PasswordConfigTest {
    private final PasswordEncoder encoder = new PasswordConfig().passwordEncoder();

    @Test
    void hashesWithFreshSaltAndVerifiesOnlyTheCorrectPassword() {
        String input = "тестовый пример";
        String first = encoder.encode(input);
        String second = encoder.encode(input);

        assertNotEquals(input, first);
        assertNotEquals(first, second);
        assertTrue(encoder.matches(input, first));
        assertTrue(encoder.matches(input, second));
        assertFalse(encoder.matches(input + "!", first));
    }

    @Test
    void verifiesGoBcryptHashWithoutEncoderPrefix() {
        // golang.org/x/crypto v0.37.0, bcrypt/bcrypt_test.go, TestBcryptingIsCorrect
        String hash = "$2a$10$XajjQvNhvvRt5GSeFk1xFeyqRrsxkhBkUiQeg0dt.wU1qD4aFDcga";

        assertTrue(encoder.matches("allmine", hash));
        assertFalse(encoder.matches("wrong", hash));
    }

    @Test
    void rejectsInputBeyondBcryptByteLimitInsteadOfTruncating() {
        String atLimit = "я".repeat(36);
        String hash = encoder.encode(atLimit);

        assertTrue(encoder.matches(atLimit, hash));
        assertThrows(IllegalArgumentException.class, () -> encoder.encode(atLimit + "a"));
    }
}
