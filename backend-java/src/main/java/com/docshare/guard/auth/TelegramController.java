package com.docshare.guard.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;

@RestController
class TelegramController {
    static final String WEBHOOK = "/api/v1/telegram/webhook";
    static final String LINK = "/api/v1/auth/telegram/link";
    private final TelegramBindings bindings;
    private final String secret;
    private final String bot;

    private final Challenges challenges;

    TelegramController(TelegramBindings bindings, Challenges challenges,
            @Value("${TELEGRAM_WEBHOOK_SECRET:}") String secret,
            @Value("${TELEGRAM_BOT_NAME:}") String bot) {
        this.bindings = bindings;
        this.challenges = challenges;
        this.secret = secret;
        this.bot = bot;
    }

    @PostMapping(LINK)
    Map<String, String> link(@CookieValue(name = TelegramBindings.COOKIE, required = false) String onboarding) {
        if (!bot.matches("[A-Za-z0-9_]{5,32}") || secret.isBlank()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        }
        return Map.of("url", "https://t.me/" + bot + "?start=" + bindings.link(onboarding));
    }

    @PostMapping(WEBHOOK)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void update(@RequestHeader(name = "X-Telegram-Bot-Api-Secret-Token", defaultValue = "") String supplied,
            @RequestBody JsonNode update) {
        if (secret.isBlank() || !MessageDigest.isEqual(secret.getBytes(StandardCharsets.UTF_8),
                supplied.getBytes(StandardCharsets.UTF_8))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        if (update.has("callback_query")) {
            var callback = update.path("callback_query");
            var sender = callback.path("from").path("id");
            String data = callback.path("data").asString("");
            if (sender.isIntegralNumber() && sender.canConvertToLong() && sender.asLong() > 0
                    && data.matches("[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}:[0-9]{2}")) {
                challenges.answer(UUID.fromString(data.substring(0, 36)), sender.asLong(),
                        Integer.parseInt(data.substring(37)));
            }
            return;
        }
        var message = update.path("message");
        var from = message.path("from").path("id");
        var chat = message.path("chat");
        var text = message.path("text");
        if (from.isIntegralNumber() && from.canConvertToLong() && chat.path("id").equals(from)
                && "private".equals(chat.path("type").asString("")) && text.isString()
                && text.asString().startsWith("/start ")) {
            try {
                bindings.bind(text.asString().substring(7), from.asLong());
            } catch (DuplicateKeyException alreadyLinked) {
                // Never move an existing binding to another user.
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Account already linked");
            }
        }
    }
}
