package com.docshare.guard.auth;

import com.docshare.guard.audit.SecurityEvents;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.LinkedHashMap;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
class LoginLimiter {
    private static final int LIMIT = 10;
    private static final int MAX_SOURCES = 10_000;
    private static final long WINDOW = Duration.ofMinutes(1).toMillis();
    private final LinkedHashMap<String, ArrayDeque<Long>> sources = new LinkedHashMap<>();
    private final SecurityEvents events;
    private final Clock clock;

    @Autowired
    LoginLimiter(SecurityEvents events) {
        this(events, Clock.systemUTC());
    }

    LoginLimiter(SecurityEvents events, Clock clock) {
        this.events = events;
        this.clock = clock;
    }

    void check(String ip) {
        if (!reserve(ip)) {
            events.record(null, "LOGIN", "RATE_LIMITED", null, null, "IP_LIMIT");
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS);
        }
    }

    // One Java instance on the demo stack. Order by last accepted request for bounded cleanup.
    private synchronized boolean reserve(String ip) {
        long now = clock.millis();
        long cutoff = now - WINDOW;
        while (!sources.isEmpty() && sources.firstEntry().getValue().getLast() <= cutoff) {
            sources.pollFirstEntry();
        }
        var times = sources.get(ip);
        if (times == null) {
            if (sources.size() >= MAX_SOURCES) {
                return false;
            }
            times = new ArrayDeque<>(LIMIT);
        }
        while (!times.isEmpty() && times.getFirst() <= cutoff) {
            times.removeFirst();
        }
        if (times.size() >= LIMIT) {
            return false;
        }
        times.addLast(now);
        sources.putLast(ip, times);
        return true;
    }
}
