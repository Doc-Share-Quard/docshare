package com.docshare.guard.auth;

import com.docshare.guard.audit.SecurityEvents;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
class RiskEngine {
    private static final LocalTime START = LocalTime.of(7, 0);
    private static final LocalTime END = LocalTime.of(22, 0);

    private final LoginAttempts attempts;
    private final SecurityEvents events;
    private final ZoneId zone;

    RiskEngine(LoginAttempts attempts, SecurityEvents events, @Value("${APP_TIME_ZONE:UTC}") String zone) {
        this.attempts = attempts;
        this.events = events;
        this.zone = ZoneId.of(zone);
    }

    Assessment evaluate(UUID user, String ip, BrowserDevice device, UUID attemptId) {
        Assessment risk = assess(attempts.knownDevice(user, device), attempts.knownIp(user, ip),
                LocalTime.now(zone), attempts.recentFailures(user));
        events.record(user, "LOGIN_RISK", risk.decision().name(), "login_attempt", attemptId,
                risk.score(), risk.reasons().toArray(String[]::new));
        return risk;
    }

    static Assessment assess(boolean knownDevice, boolean knownIp, LocalTime time, int recentFailures) {
        List<String> reasons = new ArrayList<>();
        int score = 0;
        if (!knownDevice) {
            score += 40;
            reasons.add("NEW_DEVICE");
        }
        if (!knownIp) {
            score += 20;
            reasons.add("NEW_IP");
        }
        if (time.isBefore(START) || !time.isBefore(END)) {
            score += 15;
            reasons.add("UNUSUAL_TIME");
        }
        if (recentFailures >= 3) {
            score += 30;
            reasons.add("REPEATED_FAILURES");
        }
        return new Assessment(score, List.copyOf(reasons));
    }

    enum Decision { ALLOW, CHALLENGE, BLOCK }

    record Assessment(int score, List<String> reasons) {
        Decision decision() {
            if (score >= 70) {
                return Decision.BLOCK;
            }
            return score >= 30 ? Decision.CHALLENGE : Decision.ALLOW;
        }
    }
}
