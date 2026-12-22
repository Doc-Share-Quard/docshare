package com.docshare.guard.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/auth")
class SessionController {
    static final String ACCESS = "docshare_access";
    static final String REFRESH = "docshare_refresh";
    private final Sessions sessions;

    SessionController(Sessions sessions) {
        this.sessions = sessions;
    }

    @GetMapping("/csrf")
    Map<String, String> csrf(CsrfToken csrf) {
        return Map.of("header", csrf.getHeaderName(), "token", csrf.getToken());
    }

    @PostMapping("/refresh")
    void refresh(@CookieValue(name = REFRESH, required = false) String refresh,
            HttpServletRequest request, HttpServletResponse response) {
        var tokens = sessions.rotate(refresh);
        if (tokens.isEmpty()) {
            response.setStatus(401);
            return;
        }
        write(response, request.isSecure(), tokens.get());
        response.setStatus(204);
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void logout(@CookieValue(name = REFRESH, required = false) String refresh,
            HttpServletRequest request, HttpServletResponse response) {
        if (refresh != null) {
            sessions.logout(refresh);
        }
        write(response, request.isSecure(), null);
    }

    static void write(HttpServletResponse response, boolean secure, Sessions.Tokens tokens) {
        cookie(response, secure, ACCESS, "/api/v1", tokens == null ? "" : tokens.access(), AccessTokens.TTL);
        cookie(response, secure, REFRESH, "/api/v1/auth", tokens == null ? "" : tokens.refresh(), Sessions.LIFETIME);
    }

    static void cookie(HttpServletResponse response, boolean secure, String name, String path,
            String value, Duration ttl) {
        response.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from(name, value).path(path)
                .httpOnly(true).secure(secure).sameSite("Lax").maxAge(value.isEmpty() ? Duration.ZERO : ttl)
                .build().toString());
    }
}
