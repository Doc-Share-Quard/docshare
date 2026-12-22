package com.docshare.guard.auth;

import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@Service
class LoginService {
    private final CredentialsService credentials;
    private final LoginAttempts attempts;
    private final RiskEngine risk;
    private final LoginPolicy policy;
    private final TelegramBindings bindings;
    private final Challenges challenges;
    private final TelegramSender telegram;
    private final Sessions sessions;
    private final TransactionTemplate transactions;

    LoginService(CredentialsService credentials, LoginAttempts attempts, RiskEngine risk, LoginPolicy policy,
            TelegramBindings bindings, Challenges challenges, TelegramSender telegram, Sessions sessions,
            TransactionTemplate transactions) {
        this.credentials = credentials;
        this.attempts = attempts;
        this.risk = risk;
        this.policy = policy;
        this.bindings = bindings;
        this.challenges = challenges;
        this.telegram = telegram;
        this.sessions = sessions;
        this.transactions = transactions;
    }

    Result login(String username, String password, String ip, BrowserDevice device) {
        UUID user = credentials.verify(username, password, ip);
        challenges.expireAbandoned(user);
        UUID attempt = attempts.begin(user, ip, device);
        var decision = risk.evaluate(user, ip, device, attempt).decision();
        if (decision == RiskEngine.Decision.ALLOW) {
            return transactions.execute(status -> issue(user, attempt, "ALLOW"));
        }

        Long account = bindings.find(user);
        long sender;
        try {
            policy.rejectBlocked(user, attempt, decision, account);
            sender = policy.requireBinding(user, attempt, account);
        } catch (ResponseStatusException denied) {
            attempts.finish(user, attempt, false,
                    decision == RiskEngine.Decision.BLOCK ? "HIGH_RISK" : "MISSING_TELEGRAM");
            throw denied;
        }

        String browser = OpaqueTokens.generate();
        var challenge = challenges.create(user, attempt, sender, browser);
        try {
            telegram.challenge(sender, challenge.id(), challenge.number());
        } catch (ResponseStatusException unavailable) {
            challenges.undelivered(challenge);
            throw unavailable;
        }
        return new Result("PENDING", null, browser, challenge.number());
    }

    Result poll(String browser, BrowserDevice device) {
        if (browser == null || browser.length() != 43) {
            return new Result("DENIED", null, null, null);
        }
        return transactions.execute(status -> {
            var result = challenges.consume(browser, device);
            if (result.challenge() == null) {
                return new Result(result.state(), null, null, null);
            }
            return issue(result.challenge().user(), result.challenge().attempt(), "MFA");
        });
    }

    private Result issue(UUID user, UUID attempt, String reason) {
        attempts.finish(user, attempt, true, reason);
        return new Result("AUTHENTICATED", sessions.start(user), null, null);
    }

    record Result(String state, Sessions.Tokens tokens, String browser, Integer number) {
        @Override
        public String toString() {
            return state;
        }
    }
}
