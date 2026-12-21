package com.docshare.guard.rebac;

import com.docshare.guard.audit.SecurityEvents;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
public class AccessGuard {
    private final RebacClient rebac;

    private final SecurityEvents events;

    public AccessGuard(RebacClient rebac, SecurityEvents events) {
        this.events = events;
        this.rebac = rebac;
    }

    public void require(UUID userId, String permission, RebacClient.Reference object) {
        if (!permits(userId, permission, object)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Access denied");
        }
    }

    public boolean permits(UUID userId, String permission, RebacClient.Reference object) {
        try {
            boolean allowed = rebac.check(userId, permission, object);
            if (!allowed) {
                events.record(userId, "ACCESS_DENIED", "DENIED", object.type(), object.id(), permission);
            }
            return allowed;
        } catch (RebacUnavailableException unavailable) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Access check unavailable");
        }
    }
}
