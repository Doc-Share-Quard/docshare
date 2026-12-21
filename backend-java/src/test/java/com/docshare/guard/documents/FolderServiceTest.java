package com.docshare.guard.documents;

import com.docshare.guard.rebac.AccessGuard;
import com.docshare.guard.rebac.RebacClient;
import com.docshare.guard.rebac.RebacClient.Reference;
import com.docshare.guard.rebac.RebacClient.Relationship;
import com.docshare.guard.rebac.RebacUnavailableException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class FolderServiceTest {
    private final UUID user = UUID.randomUUID();
    private final UUID parent = UUID.randomUUID();
    private final Reference parentReference = new Reference("folder", parent);
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
    private final AccessGuard guard = mock(AccessGuard.class);
    private final RebacClient rebac = mock(RebacClient.class);
    private final FileStorage storage = mock(FileStorage.class);
    private final FolderService folders = new FolderService(jdbc, new TransactionTemplate(transactions),
            guard, rebac, storage, new UploadType("application/pdf,image/png,image/jpeg"));

    @BeforeEach
    void startTestTransaction() {
        when(transactions.getTransaction(any())).thenAnswer(unused -> new SimpleTransactionStatus());
    }

    @Test
    void excludesChildrenThatGoDoesNotAllow() {
        var visible = new FolderService.Entry(UUID.randomUUID(), "document", "Visible");
        var hidden = new FolderService.Entry(UUID.randomUUID(), "document", "Hidden");
        when(jdbc.query(contains("SELECT id, object_type, name"),
                org.mockito.ArgumentMatchers.<RowMapper<FolderService.Entry>>any(), eq(parent)))
                .thenReturn(List.of(visible, hidden));
        when(guard.permits(user, "read", visible.reference())).thenReturn(true);

        assertEquals(List.of(visible), folders.contents(user, parent));
        verify(guard).require(user, "read", parentReference);
    }

    @Test
    void rejectsDeletingNonemptyFolder() {
        when(jdbc.queryForObject(contains("SELECT EXISTS"), eq(Boolean.class), eq(parent))).thenReturn(true);
        assertEquals(HttpStatus.CONFLICT,
                assertThrows(ResponseStatusException.class, () -> folders.deleteEmpty(user, parent)).getStatusCode());
        verify(jdbc, never()).update(anyString(), any(UUID.class));
        verify(transactions).rollback(any());
    }

    @Test
    void rollsBackFolderAndAttemptsToRemoveUncertainRelations() {
        when(jdbc.queryForObject(contains("WITH RECURSIVE"), eq(Integer.class), eq(parent), eq(32)))
                .thenReturn(1);
        doThrow(new RebacUnavailableException("timeout")).when(rebac).addRelationship(
                argThat(tuple -> tuple.relation().equals("owner")));

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, assertThrows(ResponseStatusException.class,
                () -> folders.createFolder(user, parent, "New folder")).getStatusCode());
        var tuple = org.mockito.ArgumentCaptor.forClass(Relationship.class);
        verify(rebac, times(2)).removeRelationship(tuple.capture());
        assertEquals(List.of("owner", "parent"), tuple.getAllValues().stream().map(Relationship::relation).toList());
        verify(transactions).rollback(any());
    }

    @Test
    void rejectsFilesThatDoNotMatchTheirExtension() {
        var file = new MockMultipartFile("file", "not-a-pdf.pdf", "application/pdf",
                "example text".getBytes(StandardCharsets.UTF_8));

        assertEquals(HttpStatus.UNSUPPORTED_MEDIA_TYPE, assertThrows(ResponseStatusException.class,
                () -> folders.upload(user, parent, file)).getStatusCode());
        verifyNoInteractions(storage, rebac, jdbc);
    }

    @Test
    void rejectsOversizeUploadBeforeReadingIt() {
        MultipartFileWithSize file = new MultipartFileWithSize(FileStorage.MAX_BYTES + 1);
        var failure = assertThrows(ResponseStatusException.class, () -> folders.upload(user, parent, file));
        assertEquals(413, failure.getStatusCode().value());
        verifyNoInteractions(storage, rebac, jdbc);
    }

    private static class MultipartFileWithSize extends MockMultipartFile {
        private final long size;

        MultipartFileWithSize(long size) {
            super("file", new byte[0]);
            this.size = size;
        }

        @Override
        public long getSize() {
            return size;
        }
    }
}
