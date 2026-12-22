package com.docshare.guard.rebac;

import com.docshare.guard.audit.SecurityEvents;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.*;

class RebacClientTest {
    private static final UUID USER = UUID.fromString("00000000-0000-0000-0000-000000000042");
    private static final RebacClient.Reference DOCUMENT = new RebacClient.Reference("document",
            UUID.fromString("00000000-0000-0000-0000-000000000501"));

    private final JsonMapper json = JsonMapper.builder().build();
    private final AtomicReference<Request> lastRequest = new AtomicReference<>();
    private HttpServer server;

    @BeforeEach
    void startStub() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.start();
    }

    @AfterEach
    void stopStub() {
        server.stop(0);
    }

    @Test
    void checkCallsGoWithTheDocumentedPayloadAndServiceToken() {
        respond("/v1/check", 200, "{\"allowed\":true,\"reason\":\"DIRECT_OWNER\"}");
        assertTrue(client().check(USER, "read", DOCUMENT));
        Request request = lastRequest.get();
        assertEquals("POST", request.method());
        assertEquals("test-service-token", request.token());
        assertEquals(json.readTree("""
                {"subject":"user:00000000-0000-0000-0000-000000000042",
                 "permission":"read",
                 "object":"document:00000000-0000-0000-0000-000000000501"}
                """), json.readTree(request.body()));
    }

    @Test
    void deniedDecisionMapsToForbidden() {
        respond("/v1/check", 200, "{\"allowed\":false}");
        var events = org.mockito.Mockito.mock(SecurityEvents.class);
        AccessGuard guard = new AccessGuard(client(), events);
        assertEquals(HttpStatus.FORBIDDEN,
                assertThrows(ResponseStatusException.class, () -> guard.require(USER, "read", DOCUMENT))
                        .getStatusCode());
        org.mockito.Mockito.verify(events).record(USER, "ACCESS_DENIED", "DENIED", DOCUMENT.type(), DOCUMENT.id(), "read");
    }

    @Test
    void upstreamFailureMapsToUnavailable() {
        respond("/v1/check", 503, "{\"allowed\":true}");
        assertUnavailable(client());
    }

    @Test
    void stringDecisionDoesNotGrantAccess() {
        respond("/v1/check", 200, "{\"allowed\":\"true\"}");
        assertUnavailable(client());
    }

    @Test
    void malformedResponseDoesNotGrantAccess() {
        respond("/v1/check", 200, "not json");
        assertUnavailable(client());
    }

    @Test
    void missingDecisionDoesNotGrantAccess() {
        respond("/v1/check", 200, "{}");
        assertUnavailable(client());
    }

    @Test
    void timeoutMapsToUnavailableEvenAfterHeadersArrive() {
        server.createContext("/v1/check", exchange -> {
            try (exchange) {
                exchange.getRequestBody().readAllBytes();
                exchange.sendResponseHeaders(200, 16);
                TimeUnit.SECONDS.sleep(1);
                exchange.getResponseBody().write("{\"allowed\":true}".getBytes(StandardCharsets.UTF_8));
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            } catch (IOException closedByClient) {
                // A timed-out client can close the exchange before this stub writes.
            }
        });
        assertUnavailable(client(Duration.ofMillis(200)));
    }

    @Test
    void writesAndRevokesTheSameRelationship() {
        server.createContext("/v1/relationships", exchange -> {
            try (exchange) {
                capture(exchange);
                String result = exchange.getRequestMethod().equals("POST") ? "ok" : "not_found";
                byte[] body = ("{\"status\":\"" + result + "\"}").getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
            }
        });
        var relationship = new RebacClient.Relationship(DOCUMENT, "viewer",
                new RebacClient.Reference("user", USER));
        RebacClient client = client();
        client.addRelationship(relationship);
        Request addition = lastRequest.get();
        client.removeRelationship(relationship);
        Request removal = lastRequest.get();
        assertEquals("POST", addition.method());
        assertEquals("DELETE", removal.method());
        assertEquals(json.readTree(addition.body()), json.readTree(removal.body()));
        assertEquals(json.readTree("""
                {"object_type":"document","object_id":"00000000-0000-0000-0000-000000000501",
                 "relation":"viewer","subject_type":"user","subject_id":"00000000-0000-0000-0000-000000000042"}
                """), json.readTree(removal.body()));
    }

    private void assertUnavailable(RebacClient client) {
        AccessGuard guard = new AccessGuard(client, org.mockito.Mockito.mock(SecurityEvents.class));
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE,
                assertThrows(ResponseStatusException.class, () -> guard.require(USER, "read", DOCUMENT))
                        .getStatusCode());
    }

    private RebacClient client() {
        return client(Duration.ofSeconds(2));
    }

    private RebacClient client(Duration timeout) {
        return new RebacClient(json, URI.create("http://127.0.0.1:" + server.getAddress().getPort()),
                "test-service-token", timeout);
    }

    private void respond(String path, int status, String body) {
        server.createContext(path, exchange -> {
            try (exchange) {
                capture(exchange);
                if (status == 204) {
                    exchange.sendResponseHeaders(status, -1);
                } else {
                    byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                    exchange.getResponseHeaders().set("Content-Type", "application/json");
                    exchange.sendResponseHeaders(status, bytes.length);
                    exchange.getResponseBody().write(bytes);
                }
            }
        });
    }

    private void capture(HttpExchange exchange) throws IOException {
        lastRequest.set(new Request(exchange.getRequestMethod(),
                exchange.getRequestHeaders().getFirst("X-Service-Token"),
                new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
    }

    private record Request(String method, String token, String body) {}
}
