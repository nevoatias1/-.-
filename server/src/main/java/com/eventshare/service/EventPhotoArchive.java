package com.eventshare.service;

import com.eventshare.repository.PhotoRepository;
import com.eventshare.repository.PhotoRepository.ArchivePhoto;
import com.eventshare.storage.PhotoStorageService;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.Normalizer;
import java.util.Locale;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

@Service
public class EventPhotoArchive {
    private static final Logger LOG = LoggerFactory.getLogger(EventPhotoArchive.class);
    private static final int BATCH_SIZE = 100;
    private final PhotoRepository photos;
    private final PhotoStorageService storage;

    public EventPhotoArchive(PhotoRepository photos, PhotoStorageService storage) {
        this.photos = photos;
        this.storage = storage;
    }

    public void write(UUID eventId, OutputStream output) throws IOException {
        UUID after = new UUID(0, 0);
        long sequence = 0;
        // Stage only one photo so a failed read never leaves a partial ZIP entry.
        Path staged = Files.createTempFile("eventshare-archive-", ".photo");
        try (var zip = new ZipOutputStream(output, StandardCharsets.UTF_8)) {
            while (true) {
                var batch = photos.archiveBatch(eventId, after, PageRequest.of(0, BATCH_SIZE));
                for (ArchivePhoto photo : batch) {
                    after = photo.getId();
                    if (!fetch(photo, staged)) continue;
                    zip.putNextEntry(new ZipEntry("%04d-%s.%s".formatted(++sequence,
                            safeName(photo.getGuestName()), extension(photo.getUrl()))));
                    Files.copy(staged, zip);
                    zip.closeEntry();
                }
                if (batch.size() < BATCH_SIZE) return;
            }
        } finally {
            Files.deleteIfExists(staged);
        }
    }

    private boolean fetch(ArchivePhoto photo, Path staged) {
        try (var input = storage.open(photo.getStorageId(), photo.getUrl());
             var output = Files.newOutputStream(staged)) {
            input.transferTo(output);
            return true;
        } catch (IOException ex) {
            LOG.warn("Skipping photo {} in event archive: {}", photo.getId(), ex.getClass().getSimpleName());
            return false;
        }
    }

    private static String safeName(String name) {
        String safe = Normalizer.normalize(name, Normalizer.Form.NFC)
                .replaceAll("[^\\p{L}\\p{M}\\p{N} -]", "_").strip();
        if (safe.isBlank()) return "guest";
        return safe.substring(0, safe.offsetByCodePoints(0, Math.min(60, safe.codePointCount(0, safe.length()))));
    }

    private static String extension(String url) {
        String path = url.split("[?#]", 2)[0];
        String suffix = path.substring(path.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
        return switch (suffix) {
            case "jpeg", "jpg", "png", "webp" -> suffix;
            default -> "bin";
        };
    }
}
