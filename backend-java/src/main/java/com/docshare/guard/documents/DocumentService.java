package com.docshare.guard.documents;

import com.docshare.guard.rebac.AccessGuard;
import com.docshare.guard.rebac.RebacClient.Reference;
import java.io.IOException;
import java.io.InputStream;
import java.util.UUID;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class DocumentService {
    private final JdbcTemplate jdbc;
    private final AccessGuard access;
    private final FileStorage storage;

    public DocumentService(JdbcTemplate jdbc, AccessGuard access, FileStorage storage) {
        this.jdbc = jdbc;
        this.access = access;
        this.storage = storage;
    }

    public void rename(UUID userId, UUID documentId, String suppliedName) {
        String name = suppliedName == null ? "" : suppliedName.strip();
        if (name.isEmpty() || name.length() > 255 || name.codePoints().anyMatch(Character::isISOControl)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid document name");
        }
        access.require(userId, "edit", new Reference("document", documentId));
        verifyUpdated(jdbc.update("""
                UPDATE app.storage_objects SET name = ?, updated_at = now()
                WHERE id = ? AND object_type = 'DOCUMENT' AND deleted_at IS NULL
                """, name, documentId));
    }

    public void delete(UUID userId, UUID documentId) {
        access.require(userId, "edit", new Reference("document", documentId));
        verifyUpdated(jdbc.update("""
                UPDATE app.storage_objects SET deleted_at = now(), updated_at = now()
                WHERE id = ? AND object_type = 'DOCUMENT' AND deleted_at IS NULL
                """, documentId));
    }

    public Download download(UUID userId, UUID documentId) {
        access.require(userId, "read", new Reference("document", documentId));
        try {
            DownloadMetadata metadata = jdbc.queryForObject("""
                    SELECT name, storage_key, byte_size FROM app.storage_objects
                    WHERE id = ? AND object_type = 'DOCUMENT' AND deleted_at IS NULL
                      AND storage_key IS NOT NULL AND byte_size IS NOT NULL
                    """, (row, index) -> new DownloadMetadata(row.getString("name"),
                    row.getString("storage_key"), row.getLong("byte_size")), documentId);
            return new Download(metadata.name(), metadata.length(), storage.open(UUID.fromString(metadata.key())));
        } catch (EmptyResultDataAccessException notFound) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Document not found");
        } catch (IOException | IllegalArgumentException storageFailure) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Document content unavailable");
        }
    }

    private void verifyUpdated(int rows) {
        if (rows == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Document not found");
        }
    }

    private record DownloadMetadata(String name, String key, long length) {}

    public record Download(String name, long length, InputStream content) {}
}
