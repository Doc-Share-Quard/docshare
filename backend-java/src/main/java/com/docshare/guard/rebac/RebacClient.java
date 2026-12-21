package com.docshare.guard.rebac;

import com.fasterxml.jackson.annotation.JsonProperty;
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
        return checkDecision(userId, permission, object).path("allowed").asBoolean();
    }

    public JsonNode checkDecision(UUID userId, String permission, Reference object) {
        JsonNode decision = parse(send("POST", "/v1/check",
                new CheckRequest("user:" + userId, permission, object.typedId())));
        if (!decision.path("allowed").isBoolean()) {
            throw new RebacUnavailableException("ReBAC check response has no boolean decision");
        }
        return decision;
    }

    public JsonNode effectiveAccess(Reference object) {
        JsonNode result = parse(send("GET",
                "/v1/objects/" + object.type() + "/" + object.id() + "/effective-access", null));
        if (!object.typedId().equals(text(result, "object"))
                || !result.path("direct").isArray() || !result.path("inherited").isArray()) {
            throw new RebacUnavailableException("Invalid ReBAC effective access response");
        }
        return result;
    }

    public void addRelationship(Relationship relationship) {
        JsonNode result = parse(send("POST", "/v1/relationships", relationship.wire()));
        if (!"ok".equals(text(result, "status"))) {
            throw new RebacUnavailableException("ReBAC did not confirm the relationship addition");
        }
    }

    public void removeRelationship(Relationship relationship) {
        JsonNode result = parse(send("DELETE", "/v1/relationships", relationship.wire()));
        String status = text(result, "status");
        if (!"deleted".equals(status) && !"not_found".equals(status)) {
            throw new RebacUnavailableException("ReBAC did not confirm the relationship removal");
        }
    }

    private String text(JsonNode object, String field) {
        JsonNode node = object.path(field);
        return node.isString() ? node.asString() : "";
    }

    private JsonNode parse(HttpResponse<String> response) {
        try {
            JsonNode value = json.readTree(response.body());
            if (value != null && value.isObject()) {
                return value;
            }
        } catch (JacksonException invalidJson) {
            throw new RebacUnavailableException("Invalid ReBAC JSON response");
        }
        throw new RebacUnavailableException("ReBAC response must be an object");
    }

    private HttpResponse<String> send(String method, String path, Object body) {
        if (token.isBlank()) {
            throw new RebacUnavailableException("ReBAC service token is missing");
        }
        HttpRequest request = HttpRequest.newBuilder(baseUrl.resolve(path))
                .header("X-Service-Token", token)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .timeout(timeout)
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)))
                .build();
        var exchange = http.sendAsync(request, HttpResponse.BodyHandlers.ofString());
        try {
            HttpResponse<String> response = exchange.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
            if (response.statusCode() != 200) {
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

    public record Reference(String type, UUID id) {
        String typedId() {
            return type + ":" + id;
        }
    }

    public record Relationship(Reference object, String relation, Reference subject) {
        private TupleRequest wire() {
            return new TupleRequest(object.type(), object.id(), relation, subject.type(), subject.id());
        }
    }

    private record CheckRequest(String subject, String permission, String object) {}

    private record TupleRequest(
            @JsonProperty("object_type") String objectType,
            @JsonProperty("object_id") UUID objectId,
            String relation,
            @JsonProperty("subject_type") String subjectType,
            @JsonProperty("subject_id") UUID subjectId) {}
}
