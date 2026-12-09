package com.docshare.guard.health;

import java.time.Instant;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping(value = "/health", produces = "application/json")
public class HealthController {
    private final HealthService health;

    public HealthController(HealthService health) {
        this.health = health;
    }

    @GetMapping("/live")
    public HealthResponse live() {
        return new HealthResponse("backend-java", "UP", null, Instant.now());
    }

    @GetMapping("/ready")
    public ResponseEntity<HealthResponse> ready() {
        boolean ready = health.databaseReady();
        String status = ready ? "UP" : "DOWN";
        return ResponseEntity.status(ready ? 200 : 503)
                .body(new HealthResponse("backend-java", status, Map.of("postgresql", status), Instant.now()));
    }
}
