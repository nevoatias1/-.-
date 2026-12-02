package com.eventshare.controller;

import com.eventshare.security.CurrentUser;
import com.eventshare.service.AlbumEmailService;
import com.eventshare.service.EventAccess;
import com.eventshare.service.EventPhotoArchive;
import com.eventshare.service.EventPhotoService;
import java.util.UUID;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

@RestController
@RequestMapping("/api/events/{id}")
public class EventPhotoController {
    private final EventAccess access;
    private final EventPhotoService photos;
    private final EventPhotoArchive archive;
    private final AlbumEmailService albums;

    public EventPhotoController(EventAccess access, EventPhotoService photos,
                                EventPhotoArchive archive, AlbumEmailService albums) {
        this.access = access;
        this.photos = photos;
        this.archive = archive;
        this.albums = albums;
    }

    @GetMapping("/photos")
    public EventPhotoService.PhotoPage list(@AuthenticationPrincipal CurrentUser user, @PathVariable UUID id,
            @RequestParam(defaultValue = "false") boolean includeDeleted,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return photos.list(user, id, includeDeleted, page, size);
    }

    @DeleteMapping("/photos/{photoId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@AuthenticationPrincipal CurrentUser user, @PathVariable UUID id, @PathVariable UUID photoId) {
        photos.setDeleted(user, id, photoId, true);
    }

    @PostMapping("/photos/{photoId}/restore")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void restore(@AuthenticationPrincipal CurrentUser user, @PathVariable UUID id, @PathVariable UUID photoId) {
        photos.setDeleted(user, id, photoId, false);
    }

    @GetMapping("/stats")
    public EventPhotoService.Stats stats(@AuthenticationPrincipal CurrentUser user, @PathVariable UUID id) {
        return photos.stats(user, id);
    }

    @GetMapping("/photos.zip")
    public ResponseEntity<StreamingResponseBody> zip(@AuthenticationPrincipal CurrentUser user, @PathVariable UUID id) {
        access.require(user, id);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("application/zip"))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename("event-" + id + "-photos.zip").build().toString())
                .body(output -> archive.write(id, output));
    }

    @PostMapping("/send-album")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public AlbumEmailService.Queued sendAlbum(@AuthenticationPrincipal CurrentUser user, @PathVariable UUID id) {
        return albums.queue(user, id);
    }
}
