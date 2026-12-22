package com.docshare.guard.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/auth")
class LoginController {
    private static final String PENDING = "docshare_pending";
    private final LoginService service;

    LoginController(LoginService service) {
        this.service = service;
    }

    @PostMapping("/login")
    Status login(@RequestBody Credentials input, @CookieValue(name = BrowserDevice.COOKIE, required = false) String key,
            HttpServletRequest request, HttpServletResponse response) {
        var device = BrowserDevice.fromCookie(key);
        var result = service.login(input.username(), input.password(), request.getRemoteAddr(), device);
        return respond(result, device, request.isSecure(), response);
    }

    @PostMapping("/challenge")
    Status poll(@CookieValue(name = PENDING, required = false) String browser,
            @CookieValue(name = BrowserDevice.COOKIE, required = false) String key,
            HttpServletRequest request, HttpServletResponse response) {
        var device = BrowserDevice.fromCookie(key);
        return respond(service.poll(browser, device), device, request.isSecure(), response);
    }

    private Status respond(LoginService.Result result, BrowserDevice device, boolean secure, HttpServletResponse response) {
        if (result.tokens() != null) {
            SessionController.write(response, secure, result.tokens());
            response.addHeader(HttpHeaders.SET_COOKIE, device.cookie(secure).toString());
        } else if ("PENDING".equals(result.state())) {
            response.setStatus(202);
            if (result.browser() != null) {
                response.addHeader(HttpHeaders.SET_COOKIE, device.cookie(secure).toString());
                SessionController.cookie(response, secure, PENDING, "/api/v1/auth/challenge",
                        result.browser(), Duration.ofSeconds(120));
            }
            return new Status(result.state(), result.number());
        } else {
            response.setStatus(403);
        }
        SessionController.cookie(response, secure, PENDING, "/api/v1/auth/challenge", "", Duration.ZERO);
        return new Status(result.state(), null);
    }

    record Credentials(String username, String password) {
        @Override
        public String toString() {
            return "Credentials[redacted]";
        }
    }

    record Status(String status, Integer number) {}
}
