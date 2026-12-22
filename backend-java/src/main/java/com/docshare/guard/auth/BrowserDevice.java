package com.docshare.guard.auth;

import java.security.SecureRandom;
import java.time.Duration;
import java.util.HexFormat;
import java.util.regex.Pattern;
import org.springframework.http.ResponseCookie;

record BrowserDevice(String key) {
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Pattern VALID = Pattern.compile("[0-9a-f]{64}");
    static final String COOKIE = "docshare_device";

    BrowserDevice {
        if (key == null || !VALID.matcher(key).matches()) {
            throw new IllegalArgumentException("Invalid device identifier");
        }
    }

    static BrowserDevice fromCookie(String value) {
        if (value != null && VALID.matcher(value).matches()) {
            return new BrowserDevice(value);
        }
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return new BrowserDevice(HexFormat.of().formatHex(bytes));
    }

    ResponseCookie cookie(boolean secure) {
        return ResponseCookie.from(COOKIE, key).httpOnly(true).secure(secure).sameSite("Strict")
                .path("/api/v1/auth").maxAge(Duration.ofDays(90)).build();
    }

    @Override
    public String toString() {
        return "BrowserDevice[redacted]";
    }
}
