package com.docshare.guard.auth;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

@Component
class TelegramSender {
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Duration TIMEOUT = Duration.ofSeconds(5);
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(TIMEOUT).build();
    private final String token;
    private final JsonMapper json;

    TelegramSender(@Value("${TELEGRAM_BOT_TOKEN:}") String token, JsonMapper json) {
        this.token = token;
        this.json = json;
    }

    void notifyBlocked(long telegramId) {
        send(Map.of("chat_id", telegramId, "text",
                "DocShare Guard заблокировал попытку входа с высоким риском."));
    }

    void challenge(long telegramId, UUID id, int number) {
        send(Map.of("chat_id", telegramId, "text", "Выберите число, показанное в DocShare Guard",
                "reply_markup", Map.of("inline_keyboard", List.of(buttons(id, number)))));
    }

    static List<Map<String, String>> buttons(UUID id, int number) {
        var choices = new ArrayList<Integer>();
        choices.add(number);
        while (choices.size() < 3) {
            int alternative = RANDOM.nextInt(10, 100);
            if (!choices.contains(alternative)) {
                choices.add(alternative);
            }
        }
        Collections.shuffle(choices, RANDOM);
        return choices.stream().map(choice -> Map.of(
                "text", choice.toString(), "callback_data", id + ":" + choice)).toList();
    }

    private void send(Map<String, Object> message) {
        if (!token.matches("[0-9]+:[A-Za-z0-9_-]+")) {
            throw unavailable();
        }
        var request = HttpRequest.newBuilder(URI.create("https://api.telegram.org/bot" + token + "/sendMessage"))
                .timeout(TIMEOUT).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(message))).build();
        try {
            var response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                throw unavailable();
            }
            var body = json.readTree(response.body());
            if (body == null || !body.path("ok").isBoolean() || !body.path("ok").asBoolean()
                    || !body.path("result").path("message_id").isIntegralNumber()) {
                throw unavailable();
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw unavailable();
        } catch (IOException | tools.jackson.core.JacksonException failure) {
            // HTTP exceptions can include the bot token embedded in the request URI.
            throw unavailable();
        }
    }

    private ResponseStatusException unavailable() {
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Telegram unavailable");
    }
}
