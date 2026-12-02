package com.eventshare.service;

import com.eventshare.model.Event;
import com.eventshare.model.Role;
import com.eventshare.repository.EventRepository;
import com.eventshare.security.CurrentUser;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class EventAccess {
    private final EventRepository events;

    public EventAccess(EventRepository events) {
        this.events = events;
    }

    public Event require(CurrentUser user, UUID id) {
        return (user.role() == Role.SUPER_ADMIN
                ? events.findById(id) : events.findByIdAndOwnerId(id, user.id()))
                .orElseThrow(EventAccess::notFound);
    }

    public Event lock(CurrentUser user, UUID id) {
        return (user.role() == Role.SUPER_ADMIN
                ? events.findForUpdateById(id) : events.findForUpdateByIdAndOwnerId(id, user.id()))
                .orElseThrow(EventAccess::notFound);
    }

    private static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "event not found");
    }
}
