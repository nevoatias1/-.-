package com.eventshare.service;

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
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.web.servlet.MultipartProperties;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@Service
public class PhotoUploadService {
    private static final Logger LOG = LoggerFactory.getLogger(PhotoUploadService.class);

    private final EventRepository events;
    private final GuestRepository guests;
    private final PhotoRepository photos;
    private final PhotoStorageService storage;
    private final long maxFileBytes;
    private final ApiRateLimiter rateLimiter;
    private final int eventPhotoCap;

    public PhotoUploadService(EventRepository events, GuestRepository guests, PhotoRepository photos,
                              PhotoStorageService storage, MultipartProperties multipart,
                              ApiRateLimiter rateLimiter, AbuseLimits limits) {
        this.events = events;
        this.guests = guests;
        this.photos = photos;
        this.storage = storage;
        this.maxFileBytes = multipart.getMaxFileSize().toBytes();
        this.rateLimiter = rateLimiter;
        this.eventPhotoCap = limits.eventPhotoCap();
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public UploadedPhoto upload(String slug, String token, MultipartFile file) {
        GuestService.requireToken(token);
        if (file.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "file is empty");
        if (file.getSize() > maxFileBytes) {
            throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "file is too large");
        }

        try (var content = new BufferedInputStream(file.getInputStream())) {
            String format = imageFormat(content);
            // Serialize count and insertion for the event, including uploads by different guests.
            Event event = events.findForUpdateByPublicSlug(slug).orElseThrow(GuestService::eventNotFound);
            Guest guest = guests.findForUpdateByEventIdAndDeviceToken(event.getId(), token)
                    .orElseThrow(GuestService::invalidToken);
            rateLimiter.upload(token);
            if (event.getStatus() != EventStatus.OPEN) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "event is not open");
            }

            // Count after taking the guest lock so this statement sees earlier committed uploads.
            long used = photos.countByEventIdAndGuestIdAndDeletedFalse(event.getId(), guest.getId());
            if (used >= event.getUploadLimitPerGuest()) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "guest upload limit reached");
            }
            if (photos.countByEventId(event.getId()) >= eventPhotoCap) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "event photo limit reached");
            }

            StoredPhoto stored = store(event.getId(), content, format);
            deleteOnRollback(stored.storageId());
            Photo photo = new Photo();
            photo.setEvent(event);
            photo.setGuest(guest);
            photo.setStorageId(stored.storageId());
            photo.setUrl(stored.url());
            photos.saveAndFlush(photo);
            return new UploadedPhoto(photo.getId(), photo.getUrl(), event.getUploadLimitPerGuest() - used - 1);
        } catch (IOException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "could not read upload", ex);
        }
    }

    private StoredPhoto store(UUID eventId, InputStream content, String format) {
        try {
            return storage.store(eventId, content, format);
        } catch (IOException | RuntimeException ex) {
            LOG.warn("Photo storage failed for event {}", eventId);
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "photo storage failed", ex);
        }
    }

    private void deleteOnRollback(String storageId) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status == STATUS_UNKNOWN) {
                    LOG.error("Unknown transaction outcome; reconcile stored photo {}", storageId);
                } else if (status == STATUS_ROLLED_BACK) {
                    try {
                        storage.delete(storageId);
                    } catch (IOException | RuntimeException ex) {
                        LOG.error("Could not delete rolled-back photo {}", storageId);
                    }
                }
            }
        });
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
        var slice = photos.findByEventIdAndDeletedFalse(event.getId(), requested);
        var items = slice.map(photo -> new GalleryPhoto(photo.getId(), photo.getUrl(),
                photo.getGuest().getName(), photo.getCreatedAt())).getContent();
        return new GalleryPage(items, page, size, slice.hasNext());
    }

    public record UploadedPhoto(UUID id, String url, long remaining) {}
    public record GalleryPhoto(UUID id, String url, String guestName, Instant createdAt) {}
    public record GalleryPage(List<GalleryPhoto> items, int page, int size, boolean hasNext) {}
}
