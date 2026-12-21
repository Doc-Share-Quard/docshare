package com.docshare.guard.auth;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.*;

class TelegramSenderTest {
    @Test
    void offersOneCorrectAnswerAndTwoDistinctAlternatives() {
        UUID id = UUID.randomUUID();
        var buttons = TelegramSender.buttons(id, 42);
        assertEquals(3, buttons.size());
        assertEquals(3, buttons.stream().map(b -> b.get("text")).distinct().count());
        assertTrue(buttons.stream().anyMatch(b -> "42".equals(b.get("text"))));
        buttons.forEach(b -> assertEquals(id + ":" + b.get("text"), b.get("callback_data")));
    }

    @Test
    void missingTokenCannotConfirmDelivery() {
        var sender = new TelegramSender("", new JsonMapper());
        var error = assertThrows(ResponseStatusException.class, () -> sender.challenge(123, UUID.randomUUID(), 42));
        assertEquals(503, error.getStatusCode().value());
    }
}
