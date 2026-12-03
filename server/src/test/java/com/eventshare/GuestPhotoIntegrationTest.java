package com.eventshare;

import static com.eventshare.model.PhotoStatus.READY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.eventshare.model.Event;
import com.eventshare.model.EventStatus;
import com.eventshare.model.Role;
import com.eventshare.repository.EventRepository;
import com.eventshare.repository.GuestRepository;
import com.eventshare.repository.PhotoRepository;
import com.eventshare.repository.UserRepository;
import com.eventshare.security.JwtService;
import com.eventshare.service.EventPhotoArchive;
import com.eventshare.service.PhotoUploadService;
import com.eventshare.storage.StubPhotoStorageService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipInputStream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers
@AutoConfigureMockMvc
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "app.jwt.secret=integration-test-secret-at-least-32-bytes",
        "app.super-admin.email=owner@example.test",
        "app.super-admin.password=owner-password",
        "app.photo.storage=stub",
        "app.client-origin=http://localhost:5173",
        "spring.servlet.multipart.max-file-size=32KB"
})
class GuestPhotoIntegrationTest {
    private static final String TOKEN_HEADER = "X-Guest-Token";
    private static final int FILE_LIMIT = 32 * 1024;
    private static final byte[] JPEG = {(byte) 0xff, (byte) 0xd8, (byte) 0xff, (byte) 0xe0};
    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0d, 0x0a, 0x1a, 0x0a};
    private static final byte[] WEBP = {'R', 'I', 'F', 'F', 0, 0, 0, 0, 'W', 'E', 'B', 'P', 'V', 'P', '8', ' '};

    @Container @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine");

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @Autowired EventRepository events;
    @Autowired UserRepository users;
    @Autowired GuestRepository guests;
    @Autowired PhotoRepository photos;
    @Autowired JdbcTemplate jdbc;
    @Autowired JwtService jwt;
    @Autowired EventPhotoArchive archive;
    @Autowired PhotoUploadService uploadService;
    @MockitoSpyBean StubPhotoStorageService storage;
    @LocalServerPort int serverPort;

    @Test
    void registrationIssuesOwnTokenAndMeReportsRemaining() throws Exception {
        Event event = event(EventStatus.OPEN, 15);
        JsonNode registered = body(register(event, Map.of("name", "  Alex  ", "email", "alex@example.test",
                        "guestToken", "A".repeat(43), "deviceToken", "B".repeat(43)))
                .andExpect(status().isCreated()));
        String token = registered.path("guestToken").asText();
        assertThat(registered.size()).isOne();
        assertThat(token).matches("[A-Za-z0-9_-]{43}").isNotIn("A".repeat(43), "B".repeat(43));
        assertThat(guests.findByEventIdAndDeviceToken(event.getId(), token).orElseThrow().getEmail())
                .isEqualTo("alex@example.test");
        mvc.perform(get(path(event) + "/guests/me").header(TOKEN_HEADER, token))
                .andExpect(status().isOk())
                .andExpect(content().json("""
                        {"name":"Alex","uploadedCount":0,"remaining":15}
                        """, org.springframework.test.json.JsonCompareMode.STRICT));
        assertThat(guest(event)).isNotEqualTo(token);
        register(event, Map.of("name", " ")).andExpect(status().isBadRequest());
        register(event, Map.of("name", "x".repeat(61))).andExpect(status().isBadRequest());
        register(event, Map.of("name", "Alex", "email", "invalid")).andExpect(status().isBadRequest());
    }

    @Test
    void uploadReportsRemainingAndDeletedPhotosFreeQuota() throws Exception {
        Event event = event(EventStatus.OPEN, 1);
        String token = guest(event);
        JsonNode result = body(upload(event, token, JPEG).andExpect(status().isCreated())
                .andExpect(jsonPath("$.remaining").value(0)));
        assertThat(result.path("url").asText()).endsWith(".jpg");
        mvc.perform(get(path(event) + "/guests/me").header(TOKEN_HEADER, token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.uploadedCount").value(1))
                .andExpect(jsonPath("$.remaining").value(0));
        upload(event, token, JPEG).andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("guest upload limit reached"));
        deletePhoto(result);
        upload(event, token, PNG).andExpect(status().isCreated()).andExpect(jsonPath("$.url").value(org.hamcrest.Matchers.endsWith(".png")));
        verify(storage, times(2)).store(eq(event.getId()), any(), any());
    }

    @Test
    void twentyConcurrentUploadsStoreExactlyFifteen() throws Exception {
        Event event = event(EventStatus.OPEN, 15);
        String token = guest(event);
        var codes = uploadConcurrently(event, Collections.nCopies(20, token)).codes();
        assertThat(codes).hasSize(20).allMatch(code -> code == 201 || code == 409);
        assertThat(codes.stream().filter(code -> code == 201).count()).isEqualTo(15);
        UUID guestId = guests.findByEventIdAndDeviceToken(event.getId(), token).orElseThrow().getId();
        assertThat(photos.countByEventIdAndGuestIdAndDeletedFalse(event.getId(), guestId)).isEqualTo(15);
        verify(storage, times(15)).store(eq(event.getId()), any(), eq("jpg"));
    }

    @Test
    void twentyDifferentGuestsWriteToSlowStorageInParallel() throws Exception {
        Event event = event(EventStatus.OPEN, 1);
        var tokens = new ArrayList<String>();
        for (int i = 0; i < 20; i++) tokens.add(guest(event));
        doAnswer(call -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            Thread.sleep(500);
            return call.callRealMethod();
        }).when(storage).store(eq(event.getId()), any(), eq("jpg"));

        var batch = uploadConcurrently(event, tokens);
        assertThat(batch.codes()).containsExactlyElementsOf(Collections.nCopies(20, 201));
        assertThat(batch.elapsed()).isLessThan(Duration.ofSeconds(3));
        System.out.printf("20 concurrent uploads with 500 ms storage delay: %d ms%n", batch.elapsed().toMillis());
        assertThat(photos.countByEventIdAndStatusAndDeletedFalse(event.getId(), READY)).isEqualTo(20);
    }

    @Test
    void storageFailureReturnsTheQuotaSlot() throws Exception {
        Event event = event(EventStatus.OPEN, 1);
        String token = guest(event);
        doThrow(new IOException("test storage failure")).doCallRealMethod()
                .when(storage).store(eq(event.getId()), any(), eq("jpg"));

        upload(event, token, JPEG).andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.message").value("photo storage failed"));
        assertThat(photos.countByEventId(event.getId())).isZero();
        mvc.perform(get(path(event) + "/guests/me").header(TOKEN_HEADER, token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.remaining").value(1));
        upload(event, token, JPEG).andExpect(status().isCreated())
                .andExpect(jsonPath("$.remaining").value(0));
    }

    @Test
    void pendingUploadIsHiddenAndExpiredReservationReleasesQuota() throws Exception {
        Event event = event(EventStatus.OPEN, 1);
        upload(event, guest(event), JPEG).andExpect(status().isCreated());
        String token = guest(event);
        var inStorage = new CountDownLatch(1);
        var resumeStorage = new CountDownLatch(1);
        doAnswer(call -> {
            inStorage.countDown();
            if (!resumeStorage.await(15, TimeUnit.SECONDS)) throw new IOException("test storage wait timed out");
            return call.callRealMethod();
        }).when(storage).store(eq(event.getId()), any(), eq("jpg"));
        try (var pool = Executors.newSingleThreadExecutor()) {
            var result = pool.submit(() -> upload(event, token, JPEG));
            try {
                assertThat(inStorage.await(5, TimeUnit.SECONDS)).isTrue();
                UUID pending = jdbc.queryForObject("select id from photos where event_id = ? and status = 'PENDING'",
                        UUID.class, event.getId());
                assertThat(pending).isNotNull();
                mvc.perform(get(path(event) + "/guests/me").header(TOKEN_HEADER, token))
                        .andExpect(status().isOk()).andExpect(jsonPath("$.uploadedCount").value(0))
                        .andExpect(jsonPath("$.remaining").value(0));
                upload(event, token, JPEG).andExpect(status().isConflict());
                mvc.perform(get(path(event) + "/photos")).andExpect(status().isOk())
                        .andExpect(jsonPath("$.items.length()").value(1));
                String auth = "Bearer " + jwt.issue(event.getOwner());
                String base = "/api/events/" + event.getId();
                mvc.perform(get(base + "/photos").param("includeDeleted", "true").header(HttpHeaders.AUTHORIZATION, auth))
                        .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1));
                mvc.perform(get(base + "/stats").header(HttpHeaders.AUTHORIZATION, auth))
                        .andExpect(status().isOk()).andExpect(jsonPath("$.photoCount").value(1));
                var bytes = new ByteArrayOutputStream();
                archive.write(event.getId(), bytes);
                try (var zip = new ZipInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
                    assertThat(zip.getNextEntry()).isNotNull();
                    assertThat(zip.readAllBytes()).isEqualTo(JPEG);
                    assertThat(zip.getNextEntry()).isNull();
                }
                uploadService.expirePendingUploads();
                assertThat(photos.existsById(pending)).isTrue();
                jdbc.update("update photos set created_at = now() - interval '11 minutes' where id = ?", pending);
                uploadService.expirePendingUploads();
                assertThat(photos.existsById(pending)).isFalse();
                mvc.perform(get(path(event) + "/guests/me").header(TOKEN_HEADER, token))
                        .andExpect(status().isOk()).andExpect(jsonPath("$.remaining").value(1));
            } finally {
                resumeStorage.countDown();
            }
            result.get(5, TimeUnit.SECONDS).andExpect(status().isConflict())
                    .andExpect(jsonPath("$.message").value("photo upload reservation expired; try again"));
        }
        verify(storage).delete(contains(event.getId().toString()));
        upload(event, token, JPEG).andExpect(status().isCreated());
    }

    @Test
    void draftAndClosedEventsRejectUploads() throws Exception {
        for (EventStatus state : new EventStatus[] {EventStatus.DRAFT, EventStatus.CLOSED}) {
            Event event = event(state, 15);
            upload(event, guest(event), JPEG).andExpect(status().isConflict())
                    .andExpect(jsonPath("$.message").value("event is not open"));
            verify(storage, times(0)).store(eq(event.getId()), any(), any());
        }
    }

    @Test
    void missingInvalidAndCrossEventTokensAreRejected() throws Exception {
        Event event = event(EventStatus.OPEN, 15);
        String otherToken = guest(event(EventStatus.OPEN, 15));
        for (String token : new String[] {null, "invalid", "z".repeat(43), otherToken}) {
            var me = get(path(event) + "/guests/me");
            if (token != null) me.header(TOKEN_HEADER, token);
            mvc.perform(me).andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.message").value("invalid guest token"));
            upload(event, token, JPEG).andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.message").value("invalid guest token"));
        }
        verify(storage, times(0)).store(eq(event.getId()), any(), any());
    }

    @Test
    void validatesMagicBytesSizeAndExactlyOneFile() throws Exception {
        Event event = event(EventStatus.OPEN, 15);
        String token = guest(event);
        upload(event, token, "not an image".getBytes(StandardCharsets.UTF_8)).andExpect(status().isUnsupportedMediaType());
        upload(event, token, new byte[FILE_LIMIT + 1]).andExpect(status().isPayloadTooLarge());
        upload(event, token, new byte[0]).andExpect(status().isBadRequest());
        mvc.perform(multipart(path(event) + "/photos").file(file(JPEG)).file(file(JPEG)).header(TOKEN_HEADER, token))
                .andExpect(status().isBadRequest());
        verify(storage, times(0)).store(eq(event.getId()), any(), any());
        upload(event, token, WEBP).andExpect(status().isCreated())
                .andExpect(jsonPath("$.url").value(org.hamcrest.Matchers.endsWith(".webp")));
    }

    @Test
    void realMultipartParserAcceptsFileAtLimitAndRejectsOversize() throws Exception {
        Event event = event(EventStatus.OPEN, 15);
        String token = guest(event);
        HttpResponse<String> accepted = realUpload(event, token, FILE_LIMIT);
        assertThat(accepted.statusCode()).isEqualTo(201);
        HttpResponse<String> oversized = realUpload(event, token, FILE_LIMIT + 1);
        assertThat(oversized.statusCode()).isEqualTo(413);
        assertThat(mapper.readTree(oversized.body()).path("message").asText()).isEqualTo("file is too large");
        verify(storage, times(1)).store(eq(event.getId()), any(), any());
    }

    @Test
    void galleryIsPaginatedNewestFirstAndOmitsDeletedAndPrivateFields() throws Exception {
        Event event = event(EventStatus.OPEN, 15);
        String token = body(register(event, Map.of("name", "Alex", "email", "alex@example.test"))
                .andExpect(status().isCreated())).path("guestToken").asText();
        JsonNode first = body(upload(event, token, JPEG).andExpect(status().isCreated()));
        JsonNode deleted = body(upload(event, token, JPEG).andExpect(status().isCreated()));
        JsonNode latest = body(upload(event, token, JPEG).andExpect(status().isCreated()));
        deletePhoto(deleted);
        body(upload(event, token, JPEG).andExpect(status().isCreated()));

        JsonNode firstPage = body(mvc.perform(get(path(event) + "/photos").param("size", "2"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.hasNext").value(true)));
        assertThat(firstPage.path("items").get(1).path("id").asText()).isEqualTo(latest.path("id").asText());
        assertThat(firstPage.path("items")).allSatisfy(item -> {
            assertThat(item.properties()).extracting(Map.Entry::getKey)
                    .containsExactlyInAnyOrder("id", "url", "guestName", "createdAt");
            assertThat(item.path("guestName").asText()).isEqualTo("Alex");
        });
        event.setStatus(EventStatus.CLOSED);
        events.save(event);
        mvc.perform(get(path(event) + "/photos").param("page", "1").param("size", "2"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.hasNext").value(false))
                .andExpect(jsonPath("$.items[0].id").value(first.path("id").asText()))
                .andExpect(jsonPath("$.items.length()").value(1));
        mvc.perform(get(path(event(EventStatus.DRAFT, 15)) + "/photos")).andExpect(status().isConflict());
        mvc.perform(get("/api/public/events/unknown/photos")).andExpect(status().isNotFound());
        mvc.perform(get(path(event) + "/photos").param("size", "101")).andExpect(status().isBadRequest());
    }

    @Test
    void databaseFailureAfterStorageDeletesTheAssetAndLeavesQuotaUnchanged() throws Exception {
        Event event = event(EventStatus.OPEN, 15);
        String token = guest(event);
        jdbc.execute("alter table photos add constraint phase4a_test_reject check (status <> 'READY' or event_id <> '"
                + event.getId() + "')");
        try {
            upload(event, token, JPEG).andExpect(status().isInternalServerError())
                    .andExpect(jsonPath("$.message").value("request failed"));
        } finally {
            jdbc.execute("alter table photos drop constraint phase4a_test_reject");
        }
        verify(storage).store(eq(event.getId()), any(), eq("jpg"));
        verify(storage).delete(contains(event.getId().toString()));
        mvc.perform(get(path(event) + "/guests/me").header(TOKEN_HEADER, token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.uploadedCount").value(0))
                .andExpect(jsonPath("$.remaining").value(15));
    }

    @Test
    void corsAllowsGuestTokenHeader() throws Exception {
        mvc.perform(options("/api/public/events/a/photos")
                        .header(HttpHeaders.ORIGIN, "http://localhost:5173")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, TOKEN_HEADER))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_HEADERS, TOKEN_HEADER));
    }

    private Event event(EventStatus status, int limit) {
        Event event = new Event();
        event.setOwner(users.findAllByRoleOrderByEmailAsc(Role.SUPER_ADMIN).getFirst());
        event.setName("Reception");
        event.setEventDate(LocalDate.of(2027, 3, 31));
        event.setStatus(status);
        event.setUploadLimitPerGuest(limit);
        return events.save(event);
    }

    private String guest(Event event) throws Exception {
        return body(register(event, Map.of("name", "Alex")).andExpect(status().isCreated())).path("guestToken").asText();
    }

    private ResultActions register(Event event, Map<String, String> fields) throws Exception {
        return mvc.perform(post(path(event) + "/guests").contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsBytes(fields)));
    }

    private ResultActions upload(Event event, String token, byte[] bytes) throws Exception {
        var request = multipart(path(event) + "/photos").file(file(bytes));
        if (token != null) request.header(TOKEN_HEADER, token);
        return mvc.perform(request);
    }

    private UploadBatch uploadConcurrently(Event event, List<String> tokens) throws Exception {
        try (var pool = Executors.newFixedThreadPool(tokens.size())) {
            var ready = new CountDownLatch(tokens.size());
            var start = new CountDownLatch(1);
            var responses = new ArrayList<Future<Integer>>();
            for (String token : tokens) {
                responses.add(pool.submit(() -> {
                    ready.countDown();
                    if (!start.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("start timed out");
                    return upload(event, token, JPEG).andReturn().getResponse().getStatus();
                }));
            }
            boolean allReady = ready.await(10, TimeUnit.SECONDS);
            long startNanos = System.nanoTime();
            start.countDown();
            assertThat(allReady).isTrue();
            var codes = new ArrayList<Integer>();
            for (var response : responses) codes.add(response.get(30, TimeUnit.SECONDS));
            return new UploadBatch(codes, Duration.ofNanos(System.nanoTime() - startNanos));
        }
    }

    private record UploadBatch(List<Integer> codes, Duration elapsed) {}

    private HttpResponse<String> realUpload(Event event, String token, int size) throws Exception {
        byte[] bytes = new byte[size];
        System.arraycopy(JPEG, 0, bytes, 0, JPEG.length);
        String boundary = "phase4a-test-boundary";
        String opening = "--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"test.jpg\"\r\n"
                + "Content-Type: image/jpeg\r\n\r\n";
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + serverPort + path(event) + "/photos"))
                .timeout(java.time.Duration.ofSeconds(10))
                .header(TOKEN_HEADER, token)
                .header(HttpHeaders.CONTENT_TYPE, "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofByteArrays(java.util.List.of(
                        opening.getBytes(StandardCharsets.UTF_8), bytes,
                        ("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8)))).build();
        try (var client = HttpClient.newHttpClient()) {
            return client.send(request, HttpResponse.BodyHandlers.ofString());
        }
    }

    private void deletePhoto(JsonNode result) {
        var photo = photos.findById(UUID.fromString(result.path("id").asText())).orElseThrow();
        photo.setDeleted(true);
        photos.save(photo);
    }

    private static MockMultipartFile file(byte[] bytes) {
        return new MockMultipartFile("file", "test.jpg", "image/jpeg", bytes);
    }

    private JsonNode body(ResultActions actions) throws Exception {
        return mapper.readTree(actions.andReturn().getResponse().getContentAsString());
    }

    private static String path(Event event) {
        return "/api/public/events/" + event.getPublicSlug();
    }
}
