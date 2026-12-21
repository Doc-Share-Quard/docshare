package com.docshare.guard.auth;

import com.docshare.guard.audit.SecurityEvents;
import com.docshare.guard.documents.FolderService;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class RegistrationServiceTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final FolderService folders = mock(FolderService.class);
    private final SecurityEvents events = mock(SecurityEvents.class);
    private final RegistrationService service = new RegistrationService(
            jdbc, new PasswordConfig().passwordEncoder(), folders, events);

    @Test
    void createsRootAndStoresOnlyHash() {
        String input = UUID.randomUUID().toString();
        UUID id = service.register(" user ", "a@example.org", "A", input, new byte[32]);
        verify(jdbc).update(contains("INSERT INTO app.users"), eq(id), eq("user"), eq("a@example.org"), eq("A"),
                argThat((String hash) -> new PasswordConfig().passwordEncoder().matches(input, hash)));
        verify(folders).createPersonalRoot(id);
        verify(events).record(id, "REGISTRATION", "SUCCESS", "user", id);
    }

    @Test
    void duplicateDoesNotCreateRoot() {
        when(jdbc.update(anyString(), any(Object[].class))).thenThrow(new DuplicateKeyException("duplicate"));
        var error = assertThrows(ResponseStatusException.class,
                () -> service.register("user", null, "A", UUID.randomUUID().toString(), new byte[32]));
        assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
        verifyNoInteractions(events, folders);
    }

    @Test
    void rejectsInvalidInputBeforeWriting() {
        for (String invalid : new String[]{null, " ", "я".repeat(37)}) {
            assertThrows(ResponseStatusException.class, () -> service.register("u", null, "A", invalid, new byte[32]));
        }
        assertThrows(ResponseStatusException.class, () -> service.register("u", "invalid", "A", "test", new byte[32]));
        verifyNoInteractions(jdbc, folders);
    }
}
