package com.docshare.guard.health;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.Map;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record HealthResponse(String service, String status, Map<String, String> checks, Instant timestamp) {}
