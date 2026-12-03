package com.eventshare.storage;

import java.io.IOException;
import java.io.InputStream;
import java.util.UUID;

public interface PhotoStorageService {
    StoredPhoto store(UUID eventId, InputStream content, String format) throws IOException;

    StoredPhoto storeCover(UUID eventId, InputStream content, String format) throws IOException;

    InputStream open(String storageId, String url) throws IOException;

    void delete(String storageId) throws IOException;

    record StoredPhoto(String storageId, String url) {}
}
