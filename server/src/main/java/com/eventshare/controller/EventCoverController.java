package com.eventshare.controller;

import com.eventshare.security.CurrentUser;
import com.eventshare.service.EventCoverService;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartHttpServletRequest;

@RestController
@RequestMapping("/api/events/{id}/cover")
public class EventCoverController {
    private final EventCoverService covers;

    public EventCoverController(EventCoverService covers) {
        this.covers = covers;
    }

    @PutMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public CoverResponse put(@AuthenticationPrincipal CurrentUser user, @PathVariable UUID id,
                             MultipartHttpServletRequest request) {
        return new CoverResponse(covers.replace(user, id, ImageUploadRequest.singleFile(request)));
    }

    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@AuthenticationPrincipal CurrentUser user, @PathVariable UUID id) {
        covers.remove(user, id);
    }

    public record CoverResponse(String coverUrl) {}
}
