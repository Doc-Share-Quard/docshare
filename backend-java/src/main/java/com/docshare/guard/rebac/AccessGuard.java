package com.docshare.guard.rebac;

import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
public class AccessGuard {
    private final RebacClient rebac;

    public AccessGuard(RebacClient rebac) {
        this.rebac = rebac;
    }

    public void require(UUID userId, String permission, RebacClient.Reference object) {
        final boolean allowed;
        try {
            allowed = rebac.check(userId, permission, object);
        } catch (RebacUnavailableException unavailable) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Access check unavailable");
        }
        if (!allowed) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Access denied");
        }
    }
}
