package com.eventshare.service;

import static com.eventshare.model.PhotoStatus.READY;

import com.eventshare.repository.GuestRepository;
import com.eventshare.repository.PhotoRepository;
import com.eventshare.security.CurrentUser;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class EventPhotoService {
    private final EventAccess access;
    private final PhotoRepository photos;
    private final GuestRepository guests;

    public EventPhotoService(EventAccess access, PhotoRepository photos, GuestRepository guests) {
        this.access = access;
        this.photos = photos;
        this.guests = guests;
    }

    @Transactional(readOnly = true)
    public PhotoPage list(CurrentUser user, UUID id, boolean includeDeleted, int page, int size) {
        access.require(user, id);
        if (page < 0 || size < 1 || size > 100 || (long) page * size > Integer.MAX_VALUE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "invalid photo pagination");
        }
        var request = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt", "id"));
        var result = includeDeleted ? photos.findByEventIdAndStatus(id, READY, request)
                : photos.findByEventIdAndStatusAndDeletedFalse(id, READY, request);
        return new PhotoPage(result.map(photo -> new PhotoItem(photo.getId(), photo.getUrl(),
                photo.getGuest().getName(), photo.getCreatedAt(), photo.isDeleted())).getContent(),
                page, size, result.hasNext());
    }

    @Transactional
    public void setDeleted(CurrentUser user, UUID id, UUID photoId, boolean deleted) {
        // Serialize moderation with uploads and event changes, which also lock the event.
        access.lock(user, id);
        var photo = photos.findByIdAndEventIdAndStatus(photoId, id, READY)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "photo not found"));
        photo.setDeleted(deleted);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Stats stats(CurrentUser user, UUID id) {
        access.require(user, id);
        return new Stats(guests.countByEventId(id), photos.countByEventIdAndStatusAndDeletedFalse(id, READY),
                guests.countByEventIdAndEmailIsNotNull(id), guests.countByEventIdAndAlbumSentAtIsNotNull(id));
    }

    public record PhotoItem(UUID id, String url, String guestName, Instant createdAt, boolean deleted) {}
    public record PhotoPage(List<PhotoItem> items, int page, int size, boolean hasNext) {}
    public record Stats(long guestCount, long photoCount, long guestsWithEmail, long emailsSent) {}
}
