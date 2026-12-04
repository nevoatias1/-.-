package com.eventshare.service;

import com.eventshare.model.EventStatus;
import com.eventshare.repository.GuestRepository;
import com.eventshare.security.CurrentUser;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.http.HttpStatus;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@Service
public class AlbumEmailService {
    private static final Logger LOG = LoggerFactory.getLogger(AlbumEmailService.class);
    private final Set<UUID> activeEvents = ConcurrentHashMap.newKeySet();
    private final EventAccess access;
    private final GuestRepository guests;
    private final JavaMailSenderImpl mailer;
    private final Executor executor;
    private final TransactionTemplate transactions;
    private final String publicAppUrl;

    public AlbumEmailService(EventAccess access, GuestRepository guests, JavaMailSenderImpl mailer,
                             @Qualifier("albumExecutor") Executor executor,
                             PlatformTransactionManager transactions, @Value("${app.public-url}") String publicAppUrl) {
        this.access = access;
        this.guests = guests;
        this.mailer = mailer;
        this.executor = executor;
        this.transactions = new TransactionTemplate(transactions);
        this.publicAppUrl = publicAppUrl.strip().replaceFirst("/+$", "");
    }

    public Queued queue(CurrentUser user, UUID eventId) {
        var event = access.require(user, eventId);
        if (event.getStatus() != EventStatus.CLOSED) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "event must be closed to send the album");
        }
        if (blank(mailer.getHost()) || blank(mailer.getUsername()) || blank(mailer.getPassword())) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "album email is not configured: set SMTP_HOST, SMTP_USERNAME and SMTP_PASSWORD");
        }
        if (!validPublicUrl()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "album email is not configured: set PUBLIC_APP_URL to a public HTTP or HTTPS URL");
        }
        if (!activeEvents.add(eventId)) return new Queued(0);

        boolean submitted = false;
        try {
            List<UUID> recipients = guests.unsentAlbumRecipients(eventId);
            if (recipients.isEmpty()) return new Queued(0);
            String link = publicAppUrl + "/e/" + event.getPublicSlug();
            String name = event.getName();
            executor.execute(() -> sendBatch(eventId, name, link, recipients));
            submitted = true;
            return new Queued(recipients.size());
        } catch (RejectedExecutionException ex) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "album email queue is full; try again later");
        } finally {
            if (!submitted) activeEvents.remove(eventId);
        }
    }

    private void sendBatch(UUID eventId, String name, String link, List<UUID> recipients) {
        try {
            for (UUID id : recipients) {
                try {
                    transactions.executeWithoutResult(status -> guests.lockAlbumRecipient(id).ifPresent(guest -> {
                        // Another server can have queued the same ID. Recheck after obtaining the DB lock.
                        if (guest.getAlbumSentAt() != null || blank(guest.getEmail())) return;
                        mailer.send(message -> {
                            var helper = new MimeMessageHelper(message, StandardCharsets.UTF_8.name());
                            helper.setFrom(mailer.getUsername());
                            helper.setTo(guest.getEmail());
                            helper.setSubject("אלבום אירועים | אלבום התמונות של " + name.replace('\r', ' ').replace('\n', ' '));
                            helper.setText("אלבום התמונות של " + name + " מוכן לצפייה:\n" + link + "\n\nאלבום אירועים");
                        });
                        guest.setAlbumSentAt(Instant.now());
                    }));
                } catch (RuntimeException ex) {
                    Throwable cause = NestedExceptionUtils.getMostSpecificCause(ex);
                    if (cause instanceof MailSendException failure && failure.getMessageExceptions().length > 0) {
                        cause = NestedExceptionUtils.getMostSpecificCause(failure.getMessageExceptions()[0]);
                    }
                    LOG.warn("Album email failed for guest {} in event {}: {}: {}",
                            id, eventId, cause.getClass().getSimpleName(), safeFailureMessage(cause.getMessage()));
                }
            }
        } finally {
            activeEvents.remove(eventId);
        }
    }

    private String safeFailureMessage(String message) {
        if (message == null) return "(no message)";
        String password = mailer.getPassword();
        String safe = blank(password) ? message : message.replace(password, "[redacted]");
        safe = safe.replaceAll("[\\p{Cntrl}\\p{Zl}\\p{Zp}]", " ").strip();
        return safe.substring(0, Math.min(safe.length(), 500));
    }

    private boolean validPublicUrl() {
        try {
            URI url = URI.create(publicAppUrl);
            return ("https".equalsIgnoreCase(url.getScheme()) || "http".equalsIgnoreCase(url.getScheme()))
                    && url.getHost() != null && url.getUserInfo() == null
                    && url.getQuery() == null && url.getFragment() == null;
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }

    public record Queued(int queued) {}
}
