package com.docshare.guard.documents;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class FileStorage {
    public static final long MAX_BYTES = 25L * 1024 * 1024;
    private final Path directory;

    public FileStorage(@Value("${docshare.storage.directory}") Path directory) {
        this.directory = directory.toAbsolutePath().normalize();
    }

    public StoredFile save(InputStream content) throws IOException {
        Files.createDirectories(directory);
        Path temporary = Files.createTempFile(directory, ".upload-", ".tmp");
        UUID key = UUID.randomUUID();
        long length = 0;
        try {
            try (var output = Files.newOutputStream(temporary)) {
                byte[] buffer = new byte[8192];
                int count;
                while ((count = content.read(buffer)) != -1) {
                    length += count;
                    if (length > MAX_BYTES) {
                        throw new FileTooLargeException();
                    }
                    output.write(buffer, 0, count);
                }
            }
            Files.move(temporary, path(key), StandardCopyOption.ATOMIC_MOVE);
            return new StoredFile(key, length);
        } catch (IOException | RuntimeException failure) {
            try {
                Files.deleteIfExists(temporary);
            } catch (IOException cleanupFailure) {
                failure.addSuppressed(cleanupFailure);
            }
            throw failure;
        }
    }

    public InputStream open(UUID key) throws IOException {
        return Files.newInputStream(path(key));
    }

    public void discard(UUID key) throws IOException {
        Files.deleteIfExists(path(key));
    }

    private Path path(UUID key) {
        return directory.resolve(key.toString());
    }

    public record StoredFile(UUID key, long length) {}

    public static class FileTooLargeException extends IOException {
        private static final long serialVersionUID = 1L;

        public FileTooLargeException() {
            super("File exceeds the 25 MiB storage limit");
        }
    }
}
