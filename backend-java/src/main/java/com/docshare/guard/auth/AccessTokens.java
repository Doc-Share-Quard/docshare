package com.docshare.guard.auth;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.stereotype.Component;

@Component
class AccessTokens {
    static final Duration TTL = Duration.ofMinutes(15);
    private static final String ISSUER = "docshare-guard";
    private final JwtEncoder encoder;
    private final NimbusJwtDecoder decoder;

    AccessTokens(@Value("${DOCSHARE_JWT_KEY:}") String configuredKey) {
        byte[] bytes = configuredKey.isEmpty() ? new SecureRandom().generateSeed(32)
                : Base64.getDecoder().decode(configuredKey);
        if (bytes.length < 32) {
            throw new IllegalArgumentException("JWT key requires at least 256 bits");
        }
        var key = new SecretKeySpec(bytes, "HmacSHA256");
        encoder = new NimbusJwtEncoder(new ImmutableSecret<>(key));
        decoder = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
        decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer(ISSUER));
    }

    String issue(UUID user, UUID session, Instant now) {
        var claims = JwtClaimsSet.builder().issuer(ISSUER).subject(user.toString())
                .claim("sid", session.toString()).issuedAt(now).expiresAt(now.plus(TTL)).build();
        var header = JwsHeader.with(MacAlgorithm.HS256).build();
        return encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }

    Identity verify(String token) {
        var jwt = decoder.decode(token);
        Instant now = Instant.now();
        if (jwt.getIssuedAt() == null || jwt.getIssuedAt().isAfter(now) || jwt.getExpiresAt() == null
                || !now.isBefore(jwt.getExpiresAt()) || jwt.getExpiresAt().isAfter(jwt.getIssuedAt().plus(TTL))
                || jwt.getSubject() == null || jwt.getClaimAsString("sid") == null) {
            throw new BadJwtException("Invalid access claims");
        }
        try {
            return new Identity(UUID.fromString(jwt.getSubject()), UUID.fromString(jwt.getClaimAsString("sid")));
        } catch (IllegalArgumentException invalid) {
            throw new BadJwtException("Invalid identity");
        }
    }

    record Identity(UUID user, UUID session) {}
}
