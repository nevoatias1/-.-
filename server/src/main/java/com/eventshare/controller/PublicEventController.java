package com.eventshare.controller;

import com.eventshare.model.EventStatus;
import com.eventshare.repository.EventRepository;
import java.time.LocalDate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/public/events")
public class PublicEventController {
    private final EventRepository events;

    public PublicEventController(EventRepository events) {
        this.events = events;
    }

    @GetMapping("/{slug}")
    public PublicEventResponse get(@PathVariable String slug) {
        var event = events.findByPublicSlug(slug).orElseThrow(EventController::notFound);
        return new PublicEventResponse(event.getName(), event.getEventDate(), event.getStatus(),
                event.getUploadLimitPerGuest(), event.getGreeting(), event.getCoverUrl());
    }

    public record PublicEventResponse(String name, LocalDate eventDate, EventStatus status, int uploadLimitPerGuest,
                                      String greeting, String coverUrl) {}
}
