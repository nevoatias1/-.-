package com.eventshare.storage;

import com.cloudinary.Cloudinary;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.net.ssl.HttpsURLConnection;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "app.photo.storage", havingValue = "cloudinary")
public class CloudinaryPhotoStorageService implements PhotoStorageService {
    private static final Logger LOG = LoggerFactory.getLogger(CloudinaryPhotoStorageService.class);
    private final Cloudinary cloudinary;
    private final String apiKey;
    private final String apiSecret;
    private final String cloudName;

    public CloudinaryPhotoStorageService(@Value("${app.photo.cloudinary.cloud-name}") String cloudName,
                                         @Value("${app.photo.cloudinary.api-key}") String apiKey,
                                         @Value("${app.photo.cloudinary.api-secret}") String apiSecret) {
        if (cloudName.isBlank() || apiKey.isBlank() || apiSecret.isBlank()) {
            throw new IllegalStateException("Cloudinary requires CLOUDINARY_CLOUD_NAME, CLOUDINARY_API_KEY and CLOUDINARY_API_SECRET");
        }
        this.cloudName = cloudName.strip();
        this.apiKey = apiKey.strip();
        this.apiSecret = apiSecret.strip();
        cloudinary = new Cloudinary(Map.of("cloud_name", this.cloudName, "api_key", this.apiKey, "api_secret", this.apiSecret));
        LOG.info("Cloudinary photo storage configured for cloud {}", safeMessage(this.cloudName));
    }

    @Override
    public StoredPhoto store(UUID eventId, InputStream content, String format) throws IOException {
        return store(eventId, "events/" + eventId, content, format);
    }

    @Override
    public StoredPhoto storeCover(UUID eventId, InputStream content, String format) throws IOException {
        return store(eventId, "events/" + eventId + "/cover", content, format);
    }

    private StoredPhoto store(UUID eventId, String folder, InputStream content, String format) throws IOException {
        String name = UUID.randomUUID().toString();
        Path staged = null;
        try {
            // The Cloudinary HTTP5 uploader accepts File and byte[], but rejects InputStream.
            staged = Files.createTempFile("eventshare-cloudinary-", "." + format);
            Files.copy(content, staged, StandardCopyOption.REPLACE_EXISTING);
            Map<?, ?> result = cloudinary.uploader().upload(staged.toFile(), Map.of(
                    "resource_type", "image", "folder", folder, "public_id", name,
                    "overwrite", false, "allowed_formats", List.of(format), "return_error", true,
                    "transformation", "fl_force_strip"));
            if (result.get("error") instanceof Map<?, ?> error) {
                throw new UploadRejected(error.get("http_code") instanceof Number code ? code.intValue() : null,
                        String.valueOf(error.get("message")));
            }
            if (result.get("public_id") instanceof String id && result.get("secure_url") instanceof String url
                    && !id.isBlank() && url.startsWith("https://")) {
                return new StoredPhoto(id, url);
            }
            delete(result.get("public_id") instanceof String id ? id : folder + "/" + name);
            throw new IOException("Cloudinary did not return the photo URL and public ID");
        } catch (IOException | RuntimeException ex) {
            String status = ex instanceof UploadRejected rejected && rejected.status != null
                    ? rejected.status.toString() : "unavailable";
            Throwable detail = ex;
            if (ex.getCause() != null && ex.getCause() != ex) detail = ex.getCause();
            LOG.warn("Cloudinary upload failed for event {}: exception={}, HTTP status={}, message={}",
                    eventId, detail.getClass().getName(), status, safeMessage(detail.getMessage()));
            throw new IOException("Cloudinary upload failed");
        } finally {
            if (staged != null) {
                try {
                    Files.deleteIfExists(staged);
                } catch (IOException ex) {
                    LOG.warn("Could not remove staged Cloudinary upload for event {}", eventId);
                }
            }
        }
    }

    private String safeMessage(String message) {
        if (message == null) return "(no message)";
        String safe = message.replace(apiSecret, "[redacted]").replace(apiKey, "[redacted]")
                .replaceAll("(?i)\\b(?:cloudinary|https?)://[^\\s]+", "[redacted URL]")
                .replaceAll("(?i)\\b(?:api[_ -]?(?:key|secret)|signature|authorization)\\s*[:=]\\s*[^\\s,;&]+",
                        "[redacted credential]")
                .replaceAll("[\\p{Cntrl}\\p{Zl}\\p{Zp}]", " ");
        return safe.substring(0, Math.min(safe.length(), 800));
    }

    private static final class UploadRejected extends IOException {
        private final Integer status;

        private UploadRejected(Integer status, String message) {
            super(message);
            this.status = status;
        }
    }


    @Override
    public InputStream open(String storageId, String url) throws IOException {
        URI uri;
        try {
            uri = URI.create(url);
        } catch (IllegalArgumentException ex) {
            throw new IOException("invalid Cloudinary delivery URL", ex);
        }
        if (!"https".equalsIgnoreCase(uri.getScheme()) || !"res.cloudinary.com".equalsIgnoreCase(uri.getHost())
                || uri.getUserInfo() != null || (uri.getPort() != -1 && uri.getPort() != 443)
                || !uri.normalize().getPath().startsWith("/" + cloudName + "/image/upload/")) {
            throw new IOException("unexpected Cloudinary delivery URL");
        }
        var connection = (HttpsURLConnection) uri.toURL().openConnection();
        connection.setInstanceFollowRedirects(false);
        connection.setConnectTimeout(5_000);
        connection.setReadTimeout(15_000);
        try {
            if (connection.getResponseCode() != 200) throw new IOException("Cloudinary photo is unavailable");
            return new FilterInputStream(connection.getInputStream()) {
                @Override
                public void close() throws IOException {
                    try {
                        super.close();
                    } finally {
                        connection.disconnect();
                    }
                }
            };
        } catch (IOException ex) {
            connection.disconnect();
            throw ex;
        }
    }

    @Override
    public void delete(String storageId) throws IOException {
        Object result = cloudinary.uploader().destroy(storageId, Map.of(
                "resource_type", "image", "invalidate", true)).get("result");
        if (!"ok".equals(result) && !"not found".equals(result)) {
            throw new IOException("Cloudinary did not confirm deletion");
        }
    }
}
