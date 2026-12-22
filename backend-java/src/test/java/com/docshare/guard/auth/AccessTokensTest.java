package com.docshare.guard.auth;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.JwtException;

import static org.junit.jupiter.api.Assertions.*;

class AccessTokensTest {
    private final AccessTokens tokens = new AccessTokens("");
    private final UUID user = UUID.randomUUID();
    private final UUID session = UUID.randomUUID();

    @Test
    void checksIdentityAndSignature() {
        String jwt = tokens.issue(user, session, Instant.now());
        assertEquals(new AccessTokens.Identity(user, session), tokens.verify(jwt));
        assertThrows(JwtException.class, () -> new AccessTokens("").verify(jwt));
        assertThrows(JwtException.class, () -> tokens.verify("invalid"));
    }

    @Test
    void rejectsExpiredEvenWithinDecoderClockSkew() {
        String jwt = tokens.issue(user, session, Instant.now().minusSeconds(901));
        assertThrows(JwtException.class, () -> tokens.verify(jwt));
        assertThrows(IllegalArgumentException.class, () -> new AccessTokens("YQ=="));
    }
}
