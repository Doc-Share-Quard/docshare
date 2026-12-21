package com.docshare.guard.documents;

import com.docshare.guard.rebac.AccessGuard;
import com.docshare.guard.rebac.RebacClient.Reference;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class DocumentServiceTest {
    private final UUID user = UUID.randomUUID();
    private final UUID document = UUID.randomUUID();
    private final Reference target = new Reference("document", document);
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final AccessGuard guard = mock(AccessGuard.class);
    private final FileStorage storage = mock(FileStorage.class);
    private final DocumentService documents = new DocumentService(jdbc, guard, storage);

    @Test
    void leavesDocumentUntouchedWhenGoIsUnavailable() {
        doThrow(new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE))
                .when(guard).require(user, "edit", target);

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE,
                assertThrows(ResponseStatusException.class, () -> documents.delete(user, document)).getStatusCode());
        verifyNoInteractions(jdbc);
    }

    @Test
    void doesNotReadMetadataOrFileWhenGoDeniesDownload() {
        doThrow(new ResponseStatusException(HttpStatus.FORBIDDEN))
                .when(guard).require(user, "read", target);

        assertEquals(HttpStatus.FORBIDDEN,
                assertThrows(ResponseStatusException.class, () -> documents.download(user, document)).getStatusCode());
        verifyNoInteractions(jdbc, storage);
    }

    @Test
    void leavesDocumentUntouchedWhenGoDeniesPermission() {
        doThrow(new ResponseStatusException(HttpStatus.FORBIDDEN))
                .when(guard).require(user, "edit", target);

        assertEquals(HttpStatus.FORBIDDEN,
                assertThrows(ResponseStatusException.class,
                        () -> documents.rename(user, document, "new name")).getStatusCode());
        verifyNoInteractions(jdbc);
    }
}
