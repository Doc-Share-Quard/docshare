package com.docshare.guard.documents;

import com.docshare.guard.rebac.AccessGuard;
import com.docshare.guard.rebac.RebacClient;
import com.docshare.guard.rebac.RebacClient.Reference;
import com.docshare.guard.rebac.RebacClient.Relationship;
import com.docshare.guard.rebac.RebacUnavailableException;
import java.io.IOException;
import java.io.PushbackInputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@Service
public class FolderService {
    private static final Logger LOG = LoggerFactory.getLogger(FolderService.class);
    private static final int MAX_DEPTH = 32;

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;
    private final AccessGuard access;
    private final RebacClient rebac;
    private final FileStorage storage;
    private final UploadType uploadType;

    FolderService(JdbcTemplate jdbc, TransactionTemplate transactions, AccessGuard access,
            RebacClient rebac, FileStorage storage, UploadType uploadType) {
        this.jdbc = jdbc;
        this.transactions = transactions;
        this.access = access;
        this.rebac = rebac;
        this.storage = storage;
        this.uploadType = uploadType;
    }

    // Called after registration has committed the user record.
    public Entry createPersonalRoot(UUID userId) {
        UUID id = UUID.randomUUID();
        Entry entry = new Entry(id, "folder", "Мои документы");
        try {
            create(userId, entry, null, () -> jdbc.update("""
                    INSERT INTO app.storage_objects (id, object_type, name, created_by, is_personal_root)
                    VALUES (?, 'FOLDER', ?, ?, TRUE)
                    """, id, entry.name(), userId));
            return entry;
        } catch (DuplicateKeyException duplicateRoot) {
            return personalRoot(userId);
        }
    }

    public Entry personalRoot(UUID userId) {
        try {
            Entry root = jdbc.queryForObject("""
                    SELECT id, name FROM app.storage_objects
                    WHERE created_by = ? AND is_personal_root AND deleted_at IS NULL
                    """, (row, index) -> new Entry(row.getObject("id", UUID.class), "folder", row.getString("name")),
                    userId);
            access.require(userId, "read", root.reference());
            return root;
        } catch (EmptyResultDataAccessException notFound) {
            throw notFound();
        }
    }

    public Entry createFolder(UUID userId, UUID parent, String suppliedName) {
        String name = checkedName(suppliedName);
        Entry entry = new Entry(UUID.randomUUID(), "folder", name);
        access.require(userId, "edit", new Reference("folder", parent));
        create(userId, entry, parent, () -> jdbc.update("""
                INSERT INTO app.storage_objects (id, object_type, name, created_by, parent_folder_id)
                VALUES (?, 'FOLDER', ?, ?, ?)
                """, entry.id(), name, userId, parent));
        return entry;
    }

    public List<Entry> contents(UUID userId, UUID folderId) {
        access.require(userId, "read", new Reference("folder", folderId));
        requireActiveFolder(folderId, false);
        return jdbc.query("""
                SELECT id, object_type, name FROM app.storage_objects
                WHERE parent_folder_id = ? AND deleted_at IS NULL
                ORDER BY object_type DESC, name, id
                """, (row, index) -> new Entry(row.getObject("id", UUID.class),
                row.getString("object_type").equals("FOLDER") ? "folder" : "document", row.getString("name")),
                folderId).stream()
                .filter(entry -> access.permits(userId, "read", entry.reference()))
                .toList();
    }

    public Entry upload(UUID userId, UUID folderId, MultipartFile file) {
        access.require(userId, "edit", new Reference("folder", folderId));
        if (file.getSize() > FileStorage.MAX_BYTES) {
            throw new ResponseStatusException(HttpStatus.CONTENT_TOO_LARGE, "File exceeds 25 MiB");
        }
        String original = Objects.toString(file.getOriginalFilename(), "").replace('\\', '/');
        String name = checkedName(original.substring(original.lastIndexOf('/') + 1));
        Entry entry = new Entry(UUID.randomUUID(), "document", name);
        String contentType;
        FileStorage.StoredFile fileOnDisk = null;
        try (var content = new PushbackInputStream(file.getInputStream(), 8)) {
            contentType = uploadType.inspect(name, content);
            fileOnDisk = storage.save(content);
        } catch (FileStorage.FileTooLargeException tooLarge) {
            throw new ResponseStatusException(HttpStatus.CONTENT_TOO_LARGE, tooLarge.getMessage());
        } catch (IOException storageFailure) {
            if (fileOnDisk != null) {
                discard(fileOnDisk.key());
            }
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Document content unavailable");
        }
        FileStorage.StoredFile saved = fileOnDisk;
        try {
            create(userId, entry, folderId, () -> jdbc.update("""
                    INSERT INTO app.storage_objects
                    (id, object_type, name, original_filename, content_type, byte_size, storage_key, created_by,
                     parent_folder_id)
                    VALUES (?, 'DOCUMENT', ?, ?, ?, ?, ?, ?, ?)
                    """, entry.id(), name, name, contentType, saved.length(), saved.key().toString(), userId, folderId));
        } catch (RuntimeException creationFailure) {
            discard(saved.key());
            throw creationFailure;
        }
        return entry;
    }

    private void discard(UUID key) {
        try {
            storage.discard(key);
        } catch (IOException cleanupFailure) {
            LOG.warn("Could not discard content after document creation failed");
        }
    }

    public void deleteEmpty(UUID userId, UUID folderId) {
        access.require(userId, "edit", new Reference("folder", folderId));
        transactions.executeWithoutResult(status -> {
            if (requireActiveFolder(folderId, true)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Personal root cannot be deleted");
            }
            Boolean hasChildren = jdbc.queryForObject("""
                    SELECT EXISTS (
                        SELECT 1 FROM app.storage_objects WHERE parent_folder_id = ? AND deleted_at IS NULL
                    )
                    """, Boolean.class, folderId);
            if (Boolean.TRUE.equals(hasChildren)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Folder is not empty");
            }
            jdbc.update("UPDATE app.storage_objects SET deleted_at = now(), updated_at = now() WHERE id = ?", folderId);
        });
    }

    private void create(UUID userId, Entry entry, UUID parent, Runnable insert) {
        List<Relationship> attempted = new ArrayList<>(2);
        try {
            transactions.executeWithoutResult(status -> {
                if (parent != null) {
                    requireActiveFolder(parent, true);
                    ensureDepth(parent);
                }
                insert.run();
                if (parent != null) {
                    add(attempted, new Relationship(entry.reference(), "parent", new Reference("folder", parent)));
                }
                add(attempted, new Relationship(entry.reference(), "owner", new Reference("user", userId)));
            });
        } catch (RuntimeException failure) {
            for (Relationship relation : attempted.reversed()) {
                try {
                    rebac.removeRelationship(relation);
                } catch (RebacUnavailableException cleanupFailure) {
                    LOG.warn("ReBAC cleanup required for object {}", entry.id());
                }
            }
            if (failure instanceof RebacUnavailableException) {
                throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Folder access service unavailable");
            }
            throw failure;
        }
    }

    private void add(List<Relationship> attempted, Relationship relation) {
        attempted.add(relation);
        rebac.addRelationship(relation);
    }

    private boolean requireActiveFolder(UUID folderId, boolean lock) {
        try {
            String sql = """
                    SELECT is_personal_root FROM app.storage_objects
                    WHERE id = ? AND object_type = 'FOLDER' AND deleted_at IS NULL
                    """;
            return Boolean.TRUE.equals(jdbc.queryForObject(lock ? sql + " FOR UPDATE" : sql,
                    Boolean.class, folderId));
        } catch (EmptyResultDataAccessException notFound) {
            throw notFound();
        }
    }

    private void ensureDepth(UUID folderId) {
        Integer depth = jdbc.queryForObject("""
                WITH RECURSIVE ancestors(id, parent_folder_id, depth) AS (
                    SELECT id, parent_folder_id, 0 FROM app.storage_objects WHERE id = ?
                    UNION ALL
                    SELECT parent.id, parent.parent_folder_id, child.depth + 1
                    FROM app.storage_objects parent JOIN ancestors child ON parent.id = child.parent_folder_id
                    WHERE child.depth < ?
                ) SELECT max(depth) FROM ancestors
                """, Integer.class, folderId, MAX_DEPTH);
        if (depth == null || depth >= MAX_DEPTH) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Maximum folder depth reached");
        }
    }

    private String checkedName(String suppliedName) {
        String name = Objects.toString(suppliedName, "").strip();
        if (name.isEmpty() || name.length() > 255 || name.codePoints().anyMatch(Character::isISOControl)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid name");
        }
        return name;
    }

    private ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Folder not found");
    }

    public record Entry(UUID id, String type, String name) {
        Reference reference() {
            return new Reference(type, id);
        }
    }
}
