package com.eventshare.storage;

import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/** Keeps local copies for ZIP downloads. Public URLs are placeholders. */
@Component
@ConditionalOnProperty(name = "app.photo.storage", havingValue = "stub")
public class StubPhotoStorageService implements PhotoStorageService {
    private final Path directory;

    public StubPhotoStorageService() throws IOException {
        directory = Files.createTempDirectory("eventshare-stub-");
    }

    @Override
    public StoredPhoto store(UUID eventId, InputStream content, String format) throws IOException {
        return store("events/" + eventId, content, format);
    }

    @Override
    public StoredPhoto storeCover(UUID eventId, InputStream content, String format) throws IOException {
        return store("events/" + eventId + "/cover", content, format);
    }

    private StoredPhoto store(String folder, InputStream content, String format) throws IOException {
        String id = folder + "/" + UUID.randomUUID();
        Path target = path(id);
        try {
            Files.copy(content, target);
        } catch (IOException ex) {
            try {
                Files.deleteIfExists(target);
            } catch (IOException cleanup) {
                ex.addSuppressed(cleanup);
            }
            throw ex;
        }
        return new StoredPhoto(id, "https://storage.invalid/" + id + "." + format);
    }

    @Override
    public InputStream open(String storageId, String url) throws IOException {
        return Files.newInputStream(path(storageId));
    }

    @Override
    public void delete(String storageId) throws IOException {
        Files.deleteIfExists(path(storageId));
    }

    @PreDestroy
    void cleanUp() throws IOException {
        try (var entries = Files.newDirectoryStream(directory)) {
            for (Path entry : entries) Files.deleteIfExists(entry);
        }
        Files.deleteIfExists(directory);
    }

    private Path path(String storageId) throws IOException {
        String[] parts = storageId.split("/");
        boolean validShape = parts.length == 3 || (parts.length == 4 && "cover".equals(parts[2]));
        if (!validShape || !"events".equals(parts[0])) throw new IOException("invalid stub storage ID");
        try {
            return directory.resolve(UUID.fromString(parts[parts.length - 1]).toString());
        } catch (IllegalArgumentException ex) {
            throw new IOException("invalid stub storage ID", ex);
        }
    }
}
