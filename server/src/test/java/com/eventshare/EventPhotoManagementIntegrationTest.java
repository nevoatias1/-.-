package com.eventshare;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.never;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.eventshare.model.Event;
import com.eventshare.model.EventStatus;
import com.eventshare.model.Guest;
import com.eventshare.model.Photo;
import com.eventshare.model.Role;
import com.eventshare.model.User;
import com.eventshare.repository.EventRepository;
import com.eventshare.repository.GuestRepository;
import com.eventshare.repository.PhotoRepository;
import com.eventshare.repository.UserRepository;
import com.eventshare.security.JwtService;
import com.eventshare.storage.StubPhotoStorageService;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.ZipInputStream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpHeaders;
import org.springframework.mail.MailSendException;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.mail.javamail.MimeMessagePreparator;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers
@AutoConfigureMockMvc
@SpringBootTest(properties = {
        "app.jwt.secret=integration-test-secret-at-least-32-bytes",
        "app.super-admin.email=owner@example.test",
        "app.super-admin.password=owner-password",
        "app.photo.storage=stub",
        "app.public-url=https://albums.example.test/",
        "app.client-origin=http://localhost:5173",
        "SMTP_HOST=smtp.example.test",
        "SMTP_USERNAME=sender@example.test",
        "SMTP_PASSWORD=test-only"
})
@ExtendWith(OutputCaptureExtension.class)
class EventPhotoManagementIntegrationTest {
    @Container @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine");

    @Autowired MockMvc mvc;
    @Autowired EventRepository events;
    @Autowired GuestRepository guests;
    @Autowired PhotoRepository photos;
    @Autowired UserRepository users;
    @Autowired JwtService jwt;
    @Autowired @Qualifier("albumExecutor") ThreadPoolTaskExecutor executor;
    @MockitoSpyBean StubPhotoStorageService storage;
    @MockitoSpyBean JavaMailSenderImpl mail;

    @Test
    void ownerCanPageDeleteAndRestoreAndPublicGalleryHidesDeleted() throws Exception {
        User owner = account(Role.HOST);
        Event event = event(owner, EventStatus.OPEN);
        Guest guest = guest(event, "דנה", null);
        Photo older = photo(event, guest, "older");
        Photo newer = photo(event, guest, "newer");
        String path = path(event);
        mvc.perform(auth(owner, get(path + "/photos").param("size", "1")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].id").value(newer.getId().toString()))
                .andExpect(jsonPath("$.items[0].guestName").value("דנה"))
                .andExpect(jsonPath("$.items[0].deleted").value(false))
                .andExpect(jsonPath("$.hasNext").value(true));
        mvc.perform(auth(owner, get(path + "/photos").param("page", "1").param("size", "1")))
                .andExpect(jsonPath("$.items[0].id").value(older.getId().toString()));
        mvc.perform(auth(owner, delete(path + "/photos/" + newer.getId()))).andExpect(status().isNoContent());
        mvc.perform(auth(owner, get(path + "/photos"))).andExpect(jsonPath("$.items.length()").value(1));
        mvc.perform(auth(owner, get(path + "/photos").param("includeDeleted", "true")))
                .andExpect(jsonPath("$.items.length()").value(2)).andExpect(jsonPath("$.items[0].deleted").value(true));
        String publicGallery = "/api/public/events/" + event.getPublicSlug() + "/photos";
        mvc.perform(get(publicGallery)).andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].id").value(older.getId().toString()));
        mvc.perform(auth(owner, post(path + "/photos/" + newer.getId() + "/restore"))).andExpect(status().isNoContent());
        mvc.perform(get(publicGallery)).andExpect(jsonPath("$.items.length()").value(2));
        verify(storage, never()).delete(newer.getStorageId());
    }

    @Test
    void anotherHostGets404OnAllRoutesAndPhotoIdsAreScopedToEvent() throws Exception {
        User owner = account(Role.HOST);
        User other = account(Role.HOST);
        User admin = users.findAllByRoleOrderByEmailAsc(Role.SUPER_ADMIN).getFirst();
        Event event = event(owner, EventStatus.CLOSED);
        Event another = event(owner, EventStatus.CLOSED);
        Photo photo = photo(event, guest(event, "Alex", null), "inside event");
        String path = path(event);
        for (var req : List.of(get(path + "/photos"), delete(path + "/photos/" + photo.getId()),
                post(path + "/photos/" + photo.getId() + "/restore"), get(path + "/stats"),
                get(path + "/photos.zip"), post(path + "/send-album"))) {
            mvc.perform(auth(other, req)).andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.message").value("event not found"));
        }
        mvc.perform(auth(owner, delete(path(another) + "/photos/" + photo.getId()))).andExpect(status().isNotFound());
        mvc.perform(auth(owner, post(path(another) + "/photos/" + photo.getId() + "/restore")))
                .andExpect(status().isNotFound());
        mvc.perform(auth(admin, get(path + "/photos"))).andExpect(status().isOk());
        mvc.perform(auth(admin, delete(path + "/photos/" + photo.getId()))).andExpect(status().isNoContent());
        mvc.perform(auth(admin, post(path + "/photos/" + photo.getId() + "/restore"))).andExpect(status().isNoContent());
        mvc.perform(get(path + "/photos.zip")).andExpect(status().isUnauthorized());
    }

    @Test
    void zipContainsExactlyNonDeletedFilesAndUsesValidUtf8Names() throws Exception {
        User owner = account(Role.HOST);
        Event event = event(owner, EventStatus.CLOSED);
        photo(event, guest(event, "דנה/לוי", null), "first bytes");
        photo(event, guest(event, "Alex", null), "second bytes");
        Photo deleted = photo(event, guest(event, "Deleted", null), "hidden bytes");
        mvc.perform(auth(owner, delete(path(event) + "/photos/" + deleted.getId()))).andExpect(status().isNoContent());

        Map<String, String> zip = zip(owner, event);
        assertThat(zip).hasSize(2);
        assertThat(zip.keySet()).allMatch(name -> name.matches("000[12]-(דנה_לוי|Alex)\\.jpg"));
        assertThat(zip.keySet()).anyMatch(name -> name.endsWith("-דנה_לוי.jpg"));
        assertThat(zip.values()).containsExactlyInAnyOrder("first bytes", "second bytes");
        verify(storage, never()).open(eq(deleted.getStorageId()), any());
    }

    @Test
    void zipReadsBeyondTheFirstMetadataBatch() throws Exception {
        User owner = account(Role.HOST);
        Event event = event(owner, EventStatus.CLOSED);
        Guest guest = guest(event, "Alex", null);
        for (int i = 0; i < 101; i++) photo(event, guest, "photo " + i);
        var entries = zip(owner, event);
        assertThat(entries).hasSize(101).containsKeys("0001-Alex.jpg", "0101-Alex.jpg");
        assertThat(entries.values()).doesNotHaveDuplicates();
    }

    @Test
    void zipSkipsReadFailureWithoutLeavingPartialEntry() throws Exception {
        User owner = account(Role.HOST);
        Event event = event(owner, EventStatus.CLOSED);
        Guest guest = guest(event, "Alex", null);
        var candidates = List.of(photo(event, guest, "first"), photo(event, guest, "second"), photo(event, guest, "third"))
                .stream().sorted(java.util.Comparator.comparing(item -> item.getId().toString())).toList();
        Photo failed = candidates.get(1);
        doReturn(new InputStream() {
            boolean readOnce;

            @Override
            public int read(byte[] bytes, int offset, int length) throws IOException {
                if (readOnce) throw new IOException("simulated read failure");
                readOnce = true;
                bytes[offset] = 42;
                return 1;
            }

            @Override
            public int read() throws IOException {
                throw new IOException("simulated read failure");
            }
        }).when(storage).open(failed.getStorageId(), failed.getUrl());

        assertThat(zip(owner, event)).isEqualTo(Map.of(
                "0001-Alex.jpg", storedText(candidates.get(0)),
                "0002-Alex.jpg", storedText(candidates.get(2))));
    }

    @Test
    void albumRequiresClosedEventAndClearConfigurationError() throws Exception {
        User owner = account(Role.HOST);
        for (EventStatus state : List.of(EventStatus.OPEN, EventStatus.DRAFT)) {
            mvc.perform(auth(owner, post(path(event(owner, state)) + "/send-album")))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("event must be closed to send the album"));
        }
        Event closed = event(owner, EventStatus.CLOSED);
        doReturn("").when(mail).getHost();
        mvc.perform(auth(owner, post(path(closed) + "/send-album")))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.message").value("album email is not configured: set SMTP_HOST, SMTP_USERNAME and SMTP_PASSWORD"));
        verify(mail, never()).send(any(MimeMessagePreparator.class));
    }

    @Test
    void albumRunsInBackgroundAndRetriesOnlyUnsentRecipients(CapturedOutput output) throws Exception {
        User owner = account(Role.HOST);
        Event event = event(owner, EventStatus.CLOSED);
        guest(event, "First", "first@example.test");
        guest(event, "No email", null);
        guest(event, "Retry", "retry@example.test");
        Guest alreadySent = guest(event, "Already sent", "sent@example.test");
        alreadySent.setAlbumSentAt(java.time.Instant.now());
        guests.save(alreadySent);
        var attempts = new CopyOnWriteArrayList<String>();
        var delivered = new CopyOnWriteArrayList<MimeMessage>();
        var firstAttempt = new AtomicBoolean(true);
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        doAnswer(invocation -> {
            var message = new MimeMessage(Session.getInstance(new Properties()));
            invocation.<MimeMessagePreparator>getArgument(0).prepare(message);
            String to = message.getAllRecipients()[0].toString();
            boolean first = firstAttempt.getAndSet(false);
            if (first) {
                entered.countDown();
                if (!release.await(10, TimeUnit.SECONDS)) throw new MailSendException("test timed out");
            }
            boolean retry = attempts.contains(to);
            attempts.add(to);
            if (to.equals("retry@example.test") && !retry) {
                throw new MailAuthenticationException(new jakarta.mail.AuthenticationFailedException(
                        "535 simulated SMTP failure for test-only"));
            }
            delivered.add(message);
            return null;
        }).when(mail).send(any(MimeMessagePreparator.class));

        try {
            mvc.perform(auth(owner, post(path(event) + "/send-album"))).andExpect(status().isAccepted())
                    .andExpect(jsonPath("$.queued").value(2));
            assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
            assertThat(delivered).isEmpty();
            mvc.perform(auth(owner, post(path(event) + "/send-album"))).andExpect(status().isAccepted())
                    .andExpect(jsonPath("$.queued").value(0));
        } finally {
            release.countDown();
        }
        awaitIdle();
        assertThat(output).contains("535 simulated SMTP failure for [redacted]").doesNotContain("for test-only");
        assertThat(attempts).containsExactlyInAnyOrder("first@example.test", "retry@example.test");
        assertThat(guests.countByEventIdAndAlbumSentAtIsNotNull(event.getId())).isEqualTo(2);

        mvc.perform(auth(owner, post(path(event) + "/send-album"))).andExpect(status().isAccepted())
                .andExpect(jsonPath("$.queued").value(1));
        awaitIdle();
        mvc.perform(auth(owner, post(path(event) + "/send-album"))).andExpect(status().isAccepted())
                .andExpect(jsonPath("$.queued").value(0));
        assertThat(attempts).containsExactlyInAnyOrder("first@example.test", "retry@example.test", "retry@example.test");
        assertThat(guests.countByEventIdAndAlbumSentAtIsNotNull(event.getId())).isEqualTo(3);
        assertThat(delivered).hasSize(2).allSatisfy(message -> {
            assertThat(message.getSubject()).contains("אלבום התמונות", event.getName());
            assertThat(message.getContent()).asString().contains(event.getName(),
                    "https://albums.example.test/e/" + event.getPublicSlug());
        });
    }

    @Test
    void statsCountOnlyThisEventsGuestsActivePhotosEmailsAndSentTimestamps() throws Exception {
        User owner = account(Role.HOST);
        Event event = event(owner, EventStatus.CLOSED);
        Guest sent = guest(event, "Dana", "sent-stats@example.test");
        sent.setAlbumSentAt(java.time.Instant.now());
        guests.save(sent);
        guest(event, "Alex", "unsent-stats@example.test");
        guest(event, "No email", null);
        photo(event, sent, "included");
        Photo removed = photo(event, sent, "excluded");
        mvc.perform(auth(owner, delete(path(event) + "/photos/" + removed.getId()))).andExpect(status().isNoContent());
        Event second = event(owner, EventStatus.CLOSED);
        photo(second, guest(second, "Other event", "another@example.test"), "other event");

        mvc.perform(auth(owner, get(path(event) + "/stats"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.guestCount").value(3)).andExpect(jsonPath("$.photoCount").value(1))
                .andExpect(jsonPath("$.guestsWithEmail").value(2)).andExpect(jsonPath("$.emailsSent").value(1));
    }

    @Test
    void corsAllowsModerationAndExposesZipFilename() throws Exception {
        mvc.perform(options("/api/events/" + UUID.randomUUID() + "/photos/" + UUID.randomUUID())
                        .header(HttpHeaders.ORIGIN, "http://localhost:5173")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "DELETE"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_METHODS, org.hamcrest.Matchers.containsString("DELETE")));
        User owner = account(Role.HOST);
        mvc.perform(auth(owner, get(path(event(owner, EventStatus.OPEN)) + "/photos.zip"))
                        .header(HttpHeaders.ORIGIN, "http://localhost:5173"))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_EXPOSE_HEADERS, HttpHeaders.CONTENT_DISPOSITION))
                .andReturn().getAsyncResult(5_000);
    }

    private void awaitIdle() {
        await().atMost(Duration.ofSeconds(10)).until(() -> executor.getActiveCount() == 0 && executor.getQueueSize() == 0);
    }

    private Map<String, String> zip(User owner, Event event) throws Exception {
        var pending = mvc.perform(auth(owner, get(path(event) + "/photos.zip")))
                .andExpect(request().asyncStarted())
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"event-" + event.getId() + "-photos.zip\""))
                .andReturn();
        pending.getAsyncResult(10_000);
        byte[] body = mvc.perform(asyncDispatch(pending)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();
        Map<String, String> entries = new LinkedHashMap<>();
        try (var zip = new ZipInputStream(new ByteArrayInputStream(body), StandardCharsets.UTF_8)) {
            for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                entries.put(entry.getName(), new String(zip.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
        return entries;
    }

    private String storedText(Photo photo) throws IOException {
        try (var input = storage.open(photo.getStorageId(), photo.getUrl())) {
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private User account(Role role) {
        User user = new User();
        user.setEmail(UUID.randomUUID() + "@example.test");
        user.setPasswordHash("unused-by-bearer-tests");
        user.setRole(role);
        return users.save(user);
    }

    private Event event(User owner, EventStatus status) {
        Event event = new Event();
        event.setOwner(owner);
        event.setName("חתונה לדוגמה");
        event.setEventDate(LocalDate.of(2027, 3, 31));
        event.setStatus(status);
        return events.save(event);
    }

    private Guest guest(Event event, String name, String email) {
        Guest guest = new Guest();
        guest.setEvent(event);
        guest.setName(name);
        guest.setEmail(email);
        guest.setDeviceToken(UUID.randomUUID().toString());
        return guests.save(guest);
    }

    private Photo photo(Event event, Guest guest, String content) throws IOException {
        var stored = storage.store(event.getId(), new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8)), "jpg");
        Photo photo = new Photo();
        photo.setEvent(event);
        photo.setGuest(guest);
        photo.setStorageId(stored.storageId());
        photo.setUrl(stored.url());
        return photos.save(photo);
    }

    private MockHttpServletRequestBuilder auth(User user, MockHttpServletRequestBuilder request) {
        return request.header(HttpHeaders.AUTHORIZATION, "Bearer " + jwt.issue(user));
    }

    private static String path(Event event) {
        return "/api/events/" + event.getId();
    }
}
