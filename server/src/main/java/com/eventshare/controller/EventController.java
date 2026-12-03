package com.eventshare.controller;

import com.eventshare.model.Event;
import com.eventshare.model.EventStatus;
import com.eventshare.model.Role;
import com.eventshare.repository.EventRepository;
import com.eventshare.repository.UserRepository;
import com.eventshare.security.CurrentUser;
import com.eventshare.service.EventAccess;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/events")
public class EventController {
    private static final Set<String> EDITABLE_FIELDS =
            Set.of("name", "eventDate", "uploadLimitPerGuest", "opensAt", "closesAt");
    private final EventRepository events;
    private final UserRepository users;
    private final EventAccess access;

    public EventController(EventRepository events, UserRepository users, EventAccess access) {
        this.events = events;
        this.users = users;
        this.access = access;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public EventResponse create(@AuthenticationPrincipal CurrentUser user, @RequestBody ObjectNode fields) {
        Event event = new Event();
        event.setOwner(users.getReferenceById(user.id()));
        applyFields(event, fields);
        return EventResponse.from(events.save(event));
    }

    @GetMapping
    @Transactional(readOnly = true)
    public List<EventResponse> list(@AuthenticationPrincipal CurrentUser user) {
        List<Event> visible = user.role() == Role.SUPER_ADMIN
                ? events.findAllByOrderByCreatedAtDescIdAsc()
                : events.findAllByOwnerIdOrderByCreatedAtDescIdAsc(user.id());
        return visible.stream().map(EventResponse::from).toList();
    }

    @GetMapping("/{id}")
    @Transactional(readOnly = true)
    public EventResponse get(@AuthenticationPrincipal CurrentUser user, @PathVariable UUID id) {
        return EventResponse.from(access.require(user, id));
    }

    @PatchMapping("/{id}")
    @Transactional
    public EventResponse edit(@AuthenticationPrincipal CurrentUser user, @PathVariable UUID id,
                              @RequestBody ObjectNode fields) {
        Event event = access.lock(user, id);
        JsonNode greeting = fields.remove("greeting");
        if (greeting != null) {
            String value = greeting.isNull() ? "" : text(greeting, "greeting").strip();
            if (value.codePointCount(0, value.length()) > 300) {
                throw badRequest("greeting must contain at most 300 characters");
            }
            if (value.indexOf(0) >= 0) {
                throw badRequest("greeting must not contain null characters");
            }
            event.setGreeting(value.isEmpty() ? null : value);
        }
        applyFields(event, fields);
        return EventResponse.from(event);
    }

    @PostMapping("/{id}/open")
    @Transactional
    public EventResponse open(@AuthenticationPrincipal CurrentUser user, @PathVariable UUID id) {
        Event event = access.lock(user, id);
        if (event.getStatus() != EventStatus.DRAFT && event.getStatus() != EventStatus.CLOSED) {
            throw badRequest("invalid event status transition");
        }
        event.setStatus(EventStatus.OPEN);
        return EventResponse.from(event);
    }

    @PostMapping("/{id}/close")
    @Transactional
    public EventResponse close(@AuthenticationPrincipal CurrentUser user, @PathVariable UUID id) {
        Event event = access.lock(user, id);
        if (event.getStatus() != EventStatus.OPEN) {
            throw badRequest("invalid event status transition");
        }
        event.setStatus(EventStatus.CLOSED);
        return EventResponse.from(event);
    }

    private static void applyFields(Event event, ObjectNode fields) {
        var names = fields.fieldNames();
        while (names.hasNext()) {
            if (!EDITABLE_FIELDS.contains(names.next())) {
                throw badRequest("request contains an unsupported event field");
            }
        }
        if (fields.has("name") || event.getName() == null) {
            String name = text(fields.get("name"), "name").strip();
            if (name.isBlank() || name.length() > 160) {
                throw badRequest("name must contain between 1 and 160 characters");
            }
            event.setName(name);
        }
        if (fields.has("eventDate") || event.getEventDate() == null) {
            try {
                event.setEventDate(LocalDate.parse(text(fields.get("eventDate"), "eventDate")));
            } catch (DateTimeParseException ex) {
                throw badRequest("eventDate must be an ISO date");
            }
        }
        if (fields.has("uploadLimitPerGuest")) {
            JsonNode limit = fields.get("uploadLimitPerGuest");
            if (!limit.isIntegralNumber() || !limit.canConvertToInt() || limit.intValue() < 1 || limit.intValue() > 50) {
                throw badRequest("uploadLimitPerGuest must be an integer between 1 and 50");
            }
            event.setUploadLimitPerGuest(limit.intValue());
        }
        if (fields.has("opensAt")) {
            event.setOpensAt(timestamp(fields.get("opensAt"), "opensAt"));
        }
        if (fields.has("closesAt")) {
            event.setClosesAt(timestamp(fields.get("closesAt"), "closesAt"));
        }
        if (event.getOpensAt() != null && event.getClosesAt() != null
                && !event.getClosesAt().isAfter(event.getOpensAt())) {
            throw badRequest("closesAt must be after opensAt");
        }
    }

    private static OffsetDateTime timestamp(JsonNode value, String field) {
        if (value.isNull()) {
            return null;
        }
        try {
            return OffsetDateTime.parse(text(value, field)).truncatedTo(ChronoUnit.MICROS);
        } catch (DateTimeParseException ex) {
            throw badRequest(field + " must be an ISO timestamp with an offset");
        }
    }

    private static String text(JsonNode value, String field) {
        if (value == null || !value.isTextual()) {
            throw badRequest(field + " must be a string");
        }
        return value.textValue();
    }

    private static ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "event not found");
    }

    public record EventResponse(UUID id, UUID ownerId, String name, LocalDate eventDate, EventStatus status,
                                int uploadLimitPerGuest, OffsetDateTime opensAt, OffsetDateTime closesAt,
                                String publicSlug, Instant createdAt, String greeting, String coverUrl) {
        static EventResponse from(Event event) {
            return new EventResponse(event.getId(), event.getOwner().getId(), event.getName(), event.getEventDate(),
                    event.getStatus(), event.getUploadLimitPerGuest(), event.getOpensAt(), event.getClosesAt(),
                    event.getPublicSlug(), event.getCreatedAt(), event.getGreeting(), event.getCoverUrl());
        }
    }
}
