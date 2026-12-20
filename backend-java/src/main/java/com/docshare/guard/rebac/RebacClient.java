package com.docshare.guard.rebac;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.convert.DurationStyle;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Component
public class RebacClient {
    private final HttpClient http;
    private final JsonMapper json;
    private final URI baseUrl;
    private final String token;
    private final Duration timeout;

    @Autowired
    public RebacClient(
            JsonMapper json,
            @Value("${docshare.rebac.base-url}") URI baseUrl,
            @Value("${docshare.rebac.service-token}") String token,
            @Value("${docshare.rebac.timeout}") String timeout) {
        this(json, baseUrl, token, DurationStyle.detectAndParse(timeout));
    }

    RebacClient(JsonMapper json, URI baseUrl, String token, Duration timeout) {
        if (timeout.isNegative() || timeout.toMillis() == 0) {
            throw new IllegalArgumentException("ReBAC timeout must be at least one millisecond");
        }
        this.http = HttpClient.newBuilder().connectTimeout(timeout).build();
        this.json = json;
        this.baseUrl = baseUrl;
        this.token = token;
        this.timeout = timeout;
    }

    public boolean check(UUID userId, String permission, Reference object) {
        HttpResponse<String> response = send("POST", "/v1/check",
                new CheckRequest(new Reference("user", userId), permission, object), 200);
        try {
            JsonNode allowed = json.readTree(response.body()).path("allowed");
            if (allowed.isBoolean()) {
                return allowed.asBoolean();
            }
        } catch (JacksonException invalidJson) {
            throw new RebacUnavailableException("Invalid ReBAC check response");
        }
        throw new RebacUnavailableException("ReBAC check response has no boolean decision");
    }

    public void addRelationship(Relationship relationship) {
        send("PUT", "/v1/relationships", relationship, 204);
    }

    public void removeRelationship(Relationship relationship) {
        send("DELETE", "/v1/relationships", relationship, 204);
    }

    private HttpResponse<String> send(String method, String path, Object body, int expectedStatus) {
        if (token.isBlank()) {
            throw new RebacUnavailableException("ReBAC service token is missing");
        }
        HttpRequest request = HttpRequest.newBuilder(baseUrl.resolve(path))
                .header("X-Service-Token", token)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .timeout(timeout)
                .method(method, HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)))
                .build();
        var exchange = http.sendAsync(request, HttpResponse.BodyHandlers.ofString());
        try {
            HttpResponse<String> response = exchange.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
            if (response.statusCode() != expectedStatus) {
                throw new RebacUnavailableException("ReBAC returned HTTP " + response.statusCode());
            }
            return response;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new RebacUnavailableException("ReBAC request interrupted");
        } catch (TimeoutException timeoutFailure) {
            throw new RebacUnavailableException("ReBAC request timed out");
        } catch (ExecutionException failed) {
            String message = failed.getCause() instanceof IOException
                    ? "ReBAC connection failed" : "ReBAC request failed";
            throw new RebacUnavailableException(message);
        } finally {
            exchange.cancel(true);
        }
    }

    public record Reference(String type, UUID id) {}

    public record Relationship(Reference object, String relation, Reference subject) {}

    private record CheckRequest(Reference subject, String permission, Reference object) {}
}
