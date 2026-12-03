package com.eventshare.controller;

import org.springframework.http.HttpStatus;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.multipart.MultipartHttpServletRequest;
import org.springframework.web.server.ResponseStatusException;

final class ImageUploadRequest {
    private ImageUploadRequest() {}

    static MultipartFile singleFile(MultipartHttpServletRequest request) {
        var files = request.getMultiFileMap();
        var uploads = files.get("file");
        if (files.size() != 1 || uploads == null || uploads.size() != 1) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "send exactly one file in the file field");
        }
        return uploads.getFirst();
    }
}
