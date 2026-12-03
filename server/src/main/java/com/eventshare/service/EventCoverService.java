package com.eventshare.service;

import com.eventshare.repository.EventRepository;
import com.eventshare.security.CurrentUser;
import com.eventshare.storage.PhotoStorageService;
import com.eventshare.storage.PhotoStorageService.StoredPhoto;
import java.io.BufferedInputStream;
import java.io.IOException;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@Service
public class EventCoverService {
    private static final Logger LOG = LoggerFactory.getLogger(EventCoverService.class);

    private final EventAccess access;
    private final EventRepository events;
    private final PhotoStorageService storage;
    private final ImageUploadValidation validation;
    private final TransactionTemplate transactions;

    EventCoverService(EventAccess access, EventRepository events, PhotoStorageService storage,
                      ImageUploadValidation validation, PlatformTransactionManager transactionManager) {
        this.access = access;
        this.events = events;
        this.storage = storage;
        this.validation = validation;
        this.transactions = new TransactionTemplate(transactionManager);
    }

    @Transactional(propagation = Propagation.NEVER)
    public String replace(CurrentUser user, UUID eventId, MultipartFile file) {
        access.require(user, eventId);
        validation.checkSize(file);
        StoredPhoto stored = upload(eventId, file);
        String previous;
        try {
            previous = swap(user, eventId, stored.storageId(), stored.url());
        } catch (RuntimeException ex) {
            discardIfUnreferenced(eventId, stored.storageId());
            throw ex;
        }
        deleteAsset(eventId, previous);
        return stored.url();
    }

    @Transactional(propagation = Propagation.NEVER)
    public void remove(CurrentUser user, UUID eventId) {
        deleteAsset(eventId, swap(user, eventId, null, null));
    }

    private StoredPhoto upload(UUID eventId, MultipartFile file) {
        StoredPhoto stored = null;
        try (var content = new BufferedInputStream(file.getInputStream())) {
            String format = ImageUploadValidation.format(content);
            try {
                stored = storage.storeCover(eventId, content, format);
            } catch (IOException | RuntimeException ex) {
                LOG.warn("Cover storage failed for event {}", eventId);
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "photo storage failed", ex);
            }
            return stored;
        } catch (IOException ex) {
            if (stored != null) deleteAsset(eventId, stored.storageId());
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "could not read upload", ex);
        }
    }

    private String swap(CurrentUser user, UUID eventId, String storageId, String url) {
        return transactions.execute(status -> {
            var event = access.lock(user, eventId);
            String previous = event.getCoverStorageId();
            event.setCover(storageId, url);
            return previous;
        });
    }

    private void discardIfUnreferenced(UUID eventId, String storageId) {
        try {
            // A failed commit can have succeeded at the database. Keep the asset if it is still current.
            if (!events.existsByIdAndCoverStorageId(eventId, storageId)) deleteAsset(eventId, storageId);
        } catch (RuntimeException ex) {
            LOG.error("Could not determine cover update outcome for event {}; reconcile asset {}", eventId, storageId);
        }
    }

    private void deleteAsset(UUID eventId, String storageId) {
        if (storageId == null) return;
        try {
            storage.delete(storageId);
        } catch (IOException | RuntimeException ex) {
            LOG.error("Could not delete cover asset {} for event {}", storageId, eventId);
        }
    }
}
