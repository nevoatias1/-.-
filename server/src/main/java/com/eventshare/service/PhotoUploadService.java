package com.eventshare.service;

import static com.eventshare.model.PhotoStatus.READY;

import com.eventshare.config.AbuseLimits;
import com.eventshare.model.Event;
import com.eventshare.model.EventStatus;
import com.eventshare.model.Guest;
import com.eventshare.model.Photo;
import com.eventshare.repository.EventRepository;
import com.eventshare.repository.GuestRepository;
import com.eventshare.repository.PhotoRepository;
import com.eventshare.security.ApiRateLimiter;
import com.eventshare.storage.PhotoStorageService;
import com.eventshare.storage.PhotoStorageService.StoredPhoto;
import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.web.servlet.MultipartProperties;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@Service
public class PhotoUploadService {
    private static final Logger LOG = LoggerFactory.getLogger(PhotoUploadService.class);
    private static final Duration PENDING_TTL = Duration.ofMinutes(10);

    private final EventRepository events;
    private final GuestRepository guests;
    private final PhotoRepository photos;
    private final PhotoStorageService storage;
    private final long maxFileBytes;
    private final ApiRateLimiter rateLimiter;
    private final int eventPhotoCap;
    private final TransactionTemplate transactions;

    public PhotoUploadService(EventRepository events, GuestRepository guests, PhotoRepository photos,
                              PhotoStorageService storage, MultipartProperties multipart,
                              ApiRateLimiter rateLimiter, AbuseLimits limits, PlatformTransactionManager transactionManager) {
        this.events = events;
        this.guests = guests;
        this.photos = photos;
        this.storage = storage;
        this.maxFileBytes = multipart.getMaxFileSize().toBytes();
        this.rateLimiter = rateLimiter;
        this.eventPhotoCap = limits.eventPhotoCap();
        this.transactions = new TransactionTemplate(transactionManager);
        this.transactions.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    @Transactional(propagation = Propagation.NEVER)
    public UploadedPhoto upload(String slug, String token, MultipartFile file) {
        GuestService.requireToken(token);
        if (file.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "file is empty");
        if (file.getSize() > maxFileBytes) {
            throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "file is too large");
        }

        try (var content = new BufferedInputStream(file.getInputStream())) {
            String format = imageFormat(content);
            Reservation reservation = transactions.execute(status -> reserve(slug, token));

            StoredPhoto stored;
            try {
                stored = storage.store(reservation.eventId(), content, format);
            } catch (IOException | RuntimeException ex) {
                discardPending(reservation.id());
                LOG.warn("Photo storage failed for event {}", reservation.eventId());
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "photo storage failed", ex);
            }
            return complete(reservation, stored);
        } catch (IOException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "could not read upload", ex);
        }
    }

    private Reservation reserve(String slug, String token) {
        // This lock serializes admission only. The committed row holds the slots during I/O.
        Event event = events.findForUpdateByPublicSlug(slug).orElseThrow(GuestService::eventNotFound);
        Guest guest = guests.findByEventIdAndDeviceToken(event.getId(), token).orElseThrow(GuestService::invalidToken);
        rateLimiter.upload(token);
        if (event.getStatus() != EventStatus.OPEN) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "event is not open");
        }
        long used = photos.countByEventIdAndGuestIdAndDeletedFalse(event.getId(), guest.getId());
        if (used >= event.getUploadLimitPerGuest()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "guest upload limit reached");
        }
        if (photos.countByEventId(event.getId()) >= eventPhotoCap) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "event photo limit reached");
        }
        Photo pending = photos.save(Photo.reserve(event, guest));
        return new Reservation(pending.getId(), event.getId(), event.getUploadLimitPerGuest() - used - 1);
    }

    private UploadedPhoto complete(Reservation reservation, StoredPhoto stored) {
        UUID id = reservation.id();
        try {
            int changed = transactions.execute(status -> photos.completePending(id, stored.storageId(), stored.url()));
            if (changed == 0) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "photo upload reservation expired; try again");
            }
            return new UploadedPhoto(id, stored.url(), reservation.remaining());
        } catch (RuntimeException ex) {
            // If the commit outcome was ambiguous, keep the asset whenever its READY row exists.
            Boolean discarded = discardPending(id);
            if (Boolean.TRUE.equals(discarded)) {
                deleteAsset(stored.storageId());
            } else if (discarded == null) {
                LOG.error("Could not determine upload outcome for photo {}; reconcile stored photo {}", id, stored.storageId());
            }
            throw ex;
        }
    }

    // True means no row references the asset. Null means the database outcome is unknown.
    private Boolean discardPending(UUID id) {
        try {
            return transactions.execute(status -> photos.deletePending(id) > 0 || !photos.existsById(id));
        } catch (RuntimeException ex) {
            LOG.warn("Could not clear pending photo {}; stale cleanup will retry", id);
            return null;
        }
    }

    private void deleteAsset(String storageId) {
        try {
            storage.delete(storageId);
        } catch (IOException | RuntimeException ex) {
            LOG.error("Could not delete uncommitted stored photo {}", storageId);
        }
    }

    @Scheduled(fixedDelay = 60_000)
    public void expirePendingUploads() {
        Instant cutoff = Instant.now().minus(PENDING_TTL);
        transactions.executeWithoutResult(status -> photos.deleteStalePending(cutoff));
    }

    private static String imageFormat(BufferedInputStream content) throws IOException {
        content.mark(16);
        byte[] header = content.readNBytes(16);
        content.reset();
        if (startsAt(header, 0, 0xff, 0xd8, 0xff)) return "jpg";
        if (startsAt(header, 0, 0x89, 'P', 'N', 'G', 0x0d, 0x0a, 0x1a, 0x0a)) return "png";
        if (startsAt(header, 0, 'R', 'I', 'F', 'F') && startsAt(header, 8, 'W', 'E', 'B', 'P')
                && (startsAt(header, 12, 'V', 'P', '8', ' ') || startsAt(header, 12, 'V', 'P', '8', 'L')
                || startsAt(header, 12, 'V', 'P', '8', 'X'))) return "webp";
        throw new ResponseStatusException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "only JPEG, PNG and WebP are supported");
    }

    private static boolean startsAt(byte[] bytes, int offset, int... signature) {
        if (bytes.length < offset + signature.length) return false;
        for (int i = 0; i < signature.length; i++) {
            if (Byte.toUnsignedInt(bytes[offset + i]) != signature[i]) return false;
        }
        return true;
    }

    @Transactional(readOnly = true)
    public GalleryPage gallery(String slug, int page, int size) {
        if (page < 0 || size < 1 || size > 100 || (long) page * size > Integer.MAX_VALUE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "invalid gallery pagination");
        }
        Event event = events.findByPublicSlug(slug).orElseThrow(GuestService::eventNotFound);
        if (event.getStatus() == EventStatus.DRAFT) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "gallery is not available yet");
        }
        var requested = PageRequest.of(page, size, Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id")));
        var slice = photos.findByEventIdAndStatusAndDeletedFalse(event.getId(), READY, requested);
        var items = slice.map(photo -> new GalleryPhoto(photo.getId(), photo.getUrl(),
                photo.getGuest().getName(), photo.getCreatedAt())).getContent();
        return new GalleryPage(items, page, size, slice.hasNext());
    }

    private record Reservation(UUID id, UUID eventId, long remaining) {}
    public record UploadedPhoto(UUID id, String url, long remaining) {}
    public record GalleryPhoto(UUID id, String url, String guestName, Instant createdAt) {}
    public record GalleryPage(List<GalleryPhoto> items, int page, int size, boolean hasNext) {}
}
