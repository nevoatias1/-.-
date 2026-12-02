package com.eventshare.controller;

import static com.eventshare.service.GuestService.TOKEN_HEADER;

import com.eventshare.security.ApiRateLimiter;
import com.eventshare.service.GuestService;
import com.eventshare.service.PhotoUploadService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartHttpServletRequest;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/public/events/{slug}")
public class PublicGuestPhotoController {
    private final GuestService guests;
    private final PhotoUploadService photos;
    private final ApiRateLimiter limits;

    public PublicGuestPhotoController(GuestService guests, PhotoUploadService photos, ApiRateLimiter limits) {
        this.guests = guests;
        this.photos = photos;
        this.limits = limits;
    }

    @PostMapping("/guests")
    @ResponseStatus(HttpStatus.CREATED)
    public GuestService.Registration register(@PathVariable String slug, @Valid @RequestBody RegisterGuest request,
                                              HttpServletRequest servletRequest) {
        limits.registration(servletRequest);
        return guests.register(slug, request.name(), request.email());
    }

    @GetMapping("/guests/me")
    public GuestService.GuestInfo me(@PathVariable String slug,
                                     @RequestHeader(name = TOKEN_HEADER, required = false) String token) {
        return guests.me(slug, token);
    }

    @PostMapping(path = "/photos", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public PhotoUploadService.UploadedPhoto upload(@PathVariable String slug,
            @RequestHeader(name = TOKEN_HEADER, required = false) String token, MultipartHttpServletRequest request) {
        var files = request.getMultiFileMap();
        var uploads = files.get("file");
        if (files.size() != 1 || uploads == null || uploads.size() != 1) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "send exactly one file in the file field");
        }
        return photos.upload(slug, token, uploads.getFirst());
    }

    @GetMapping("/photos")
    public PhotoUploadService.GalleryPage gallery(@PathVariable String slug,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return photos.gallery(slug, page, size);
    }

    public record RegisterGuest(@NotBlank @Size(max = 60) String name, @Email @Size(max = 320) String email) {}
}
