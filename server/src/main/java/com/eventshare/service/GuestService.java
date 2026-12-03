package com.eventshare.service;

import static com.eventshare.model.PhotoStatus.READY;

import com.eventshare.config.AbuseLimits;
import com.eventshare.model.Event;
import com.eventshare.model.Guest;
import com.eventshare.repository.EventRepository;
import com.eventshare.repository.GuestRepository;
import com.eventshare.repository.PhotoRepository;
import java.security.SecureRandom;
import java.util.Base64;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class GuestService {
    public static final String TOKEN_HEADER = "X-Guest-Token";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final EventRepository events;
    private final GuestRepository guests;
    private final PhotoRepository photos;
    private final int guestCap;

    public GuestService(EventRepository events, GuestRepository guests, PhotoRepository photos, AbuseLimits limits) {
        this.events = events;
        this.guests = guests;
        this.photos = photos;
        this.guestCap = limits.eventGuestCap();
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Registration register(String slug, String name, String email) {
        Event event = events.findForUpdateByPublicSlug(slug).orElseThrow(GuestService::eventNotFound);
        if (guests.countByEventId(event.getId()) >= guestCap) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "event guest limit reached");
        }
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        Guest guest = new Guest();
        guest.setEvent(event);
        guest.setName(name.strip());
        guest.setEmail(email == null ? null : email.strip());
        guest.setDeviceToken(token);
        guests.save(guest);
        return new Registration(token);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public GuestInfo me(String slug, String token) {
        requireToken(token);
        Event event = events.findByPublicSlug(slug).orElseThrow(GuestService::eventNotFound);
        Guest guest = guests.findByEventIdAndDeviceToken(event.getId(), token)
                .orElseThrow(GuestService::invalidToken);
        long uploaded = photos.countByEventIdAndGuestIdAndStatusAndDeletedFalse(event.getId(), guest.getId(), READY);
        long reserved = photos.countByEventIdAndGuestIdAndDeletedFalse(event.getId(), guest.getId());
        return new GuestInfo(guest.getName(), uploaded, Math.max(0, event.getUploadLimitPerGuest() - reserved));
    }

    static void requireToken(String token) {
        if (token == null || !token.matches("[A-Za-z0-9_-]{43}")) throw invalidToken();
    }

    static ResponseStatusException invalidToken() {
        return new ResponseStatusException(HttpStatus.UNAUTHORIZED, "invalid guest token");
    }

    static ResponseStatusException eventNotFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "event not found");
    }

    public record Registration(String guestToken) {}
    public record GuestInfo(String name, long uploadedCount, long remaining) {}
}
