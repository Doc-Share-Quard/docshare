package com.docshare.guard.auth;

import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
class RegistrationController {
    private final RegistrationService registrations;

    RegistrationController(RegistrationService registrations) {
        this.registrations = registrations;
    }

    @PostMapping("/api/v1/auth/register")
    @ResponseStatus(HttpStatus.CREATED)
    Registered register(@RequestBody Registration input) {
        return new Registered(registrations.register(input.username(), input.email(), input.displayName(), input.password()));
    }

    record Registered(UUID id) {}

    record Registration(String username, String email, String displayName, String password) {
        @Override
        public String toString() {
            return "Registration[redacted]";
        }
    }
}
