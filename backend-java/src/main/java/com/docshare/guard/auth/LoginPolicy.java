package com.docshare.guard.auth;

import com.docshare.guard.audit.SecurityEvents;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
class LoginPolicy {
    private final TelegramSender telegram;
    private final SecurityEvents events;

    LoginPolicy(TelegramSender telegram, SecurityEvents events) {
        this.telegram = telegram;
        this.events = events;
    }

    void rejectBlocked(UUID user, UUID attempt, RiskEngine.Decision decision, Long telegramId) {
        if (decision != RiskEngine.Decision.BLOCK) {
            return;
        }
        events.record(user, "LOGIN_BLOCKED", "DENIED", "login_attempt", attempt, "HIGH_RISK");
        if (telegramId != null) {
            try {
                telegram.notifyBlocked(telegramId);
            } catch (ResponseStatusException unavailable) {
                events.record(user, "TELEGRAM_NOTIFICATION", "FAILURE", "login_attempt", attempt);
            }
        }
        throw new ResponseStatusException(HttpStatus.FORBIDDEN);
    }
}
