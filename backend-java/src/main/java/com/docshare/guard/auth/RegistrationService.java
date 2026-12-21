package com.docshare.guard.auth;

import com.docshare.guard.audit.SecurityEvents;
import com.docshare.guard.documents.FolderService;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
class RegistrationService {
    private final JdbcTemplate jdbc;
    private final PasswordEncoder passwords;
    private final FolderService folders;

    private final SecurityEvents events;

    RegistrationService(JdbcTemplate jdbc, PasswordEncoder passwords, FolderService folders, SecurityEvents events) {
        this.events = events;
        this.jdbc = jdbc;
        this.passwords = passwords;
        this.folders = folders;
    }

    @Transactional
    public UUID register(String username, String email, String displayName, String password, byte[] onboardingHash) {
        String login = required(username, 80);
        String name = required(displayName, 120);
        String address = email == null ? null : required(email, 254);
        if (login.matches("(?s).*\\s.*") || (address != null && !address.matches("[^@\\s]+@[^@\\s]+"))
                || password == null || password.isBlank() || password.indexOf(0) >= 0
                || password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }

        UUID id = UUID.randomUUID();
        try {
            jdbc.update("""
                    INSERT INTO app.users (id, username, email, display_name, password_hash)
                    VALUES (?, ?, ?, ?, ?)
                    """, id, login, address, name, passwords.encode(password));
        } catch (DuplicateKeyException duplicate) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Account already exists");
        }
        jdbc.update("""
                INSERT INTO app.telegram_bindings (user_id, onboarding_hash, expires_at)
                VALUES (?, ?, now() + interval '15 minutes')
                """, id, onboardingHash);
        events.record(id, "REGISTRATION", "SUCCESS", "user", id);
        folders.createPersonalRoot(id);
        return id;
    }

    private String required(String value, int limit) {
        if (value == null || value.isBlank() || value.strip().length() > limit || value.indexOf(0) >= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        return value.strip();
    }
}
