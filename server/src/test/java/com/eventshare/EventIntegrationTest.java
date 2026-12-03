package com.eventshare;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.eventshare.repository.EventRepository;
import com.eventshare.storage.PhotoStorageService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayInputStream;
import java.nio.file.NoSuchFileException;
import java.util.Map;
import java.util.UUID;
import java.util.zip.ZipInputStream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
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
        "app.abuse.event-photo-cap=1",
        "app.abuse.login-ip-limit=100",
        "app.abuse.login-email-limit=100"
})
class EventIntegrationTest {
    private static final String EVENTS = "/api/events";
    private static final Map<String, String> EVENT = Map.of("name", "Reception", "eventDate", "2027-03-31");

    @Container @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine");

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @Autowired EventRepository events;
    @Autowired PhotoStorageService storage;

    @Test
    void hostCreatesListsReadsEditsOpensClosesAndReopensOwnEvent() throws Exception {
        Account host = host(admin());
        JsonNode event = create(host);
        String url = path(event);
        assertThat(event.path("ownerId").asText()).isEqualTo(host.id());
        assertThat(event.path("status").asText()).isEqualTo("DRAFT");
        assertThat(event.path("publicSlug").asText()).isNotBlank();
        assertThat(event.path("uploadLimitPerGuest").asInt()).isEqualTo(15);
        assertThat(list(host)).containsExactly(event);
        request(host, get(url)).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(event.path("id").asText()));
        request(host, json(patch(url), Map.of("name", "Dinner", "eventDate", "2027-04-01",
                "uploadLimitPerGuest", 50, "opensAt", "2027-04-01T09:00:00Z", "closesAt", "2027-04-01T12:00:00Z")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.name").value("Dinner"))
                .andExpect(jsonPath("$.eventDate").value("2027-04-01"))
                .andExpect(jsonPath("$.uploadLimitPerGuest").value(50));
        request(host, patch(url).contentType(MediaType.APPLICATION_JSON).content("{\"opensAt\":null}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.opensAt").isEmpty())
                .andExpect(jsonPath("$.closesAt").isNotEmpty());
        request(host, post(url + "/open")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("OPEN"));
        request(host, post(url + "/close")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CLOSED"));
        request(host, post(url + "/open")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("OPEN"));
        request(host, get(url)).andExpect(status().isOk()).andExpect(jsonPath("$.name").value("Dinner"))
                .andExpect(jsonPath("$.status").value("OPEN"))
                .andExpect(jsonPath("$.publicSlug").value(event.path("publicSlug").asText()));
    }

    @Test
    void hostGets404ForEveryOperationOnAnotherHostsEvent() throws Exception {
        Account admin = admin();
        String url = path(create(host(admin)));
        Account other = host(admin);
        for (var req : new MockHttpServletRequestBuilder[] {
                get(url), json(patch(url), Map.of("greeting", "Other")), post(url + "/open"), post(url + "/close"),
                cover(url).file(jpeg(1)), delete(url + "/cover")
        }) {
            request(other, req).andExpect(status().isNotFound())
                    .andExpect(content().json("{\"message\":\"event not found\"}"));
        }
    }

    @Test
    void listsAreScopedToHostAndSuperAdminCanManageAllEvents() throws Exception {
        Account admin = admin();
        Account first = host(admin);
        Account second = host(admin);
        JsonNode firstEvent = create(first);
        JsonNode secondEvent = create(second);
        JsonNode adminEvent = create(admin);
        assertThat(adminEvent.path("ownerId").asText()).isEqualTo(admin.id());
        assertThat(list(first)).containsExactly(firstEvent);
        assertThat(list(second)).containsExactly(secondEvent);
        assertThat(list(admin)).contains(firstEvent, secondEvent, adminEvent);
        request(admin, get(path(secondEvent))).andExpect(status().isOk());
        request(admin, json(patch(path(secondEvent)), Map.of("name", "Updated"))).andExpect(status().isOk());
        request(admin, post(path(secondEvent) + "/open")).andExpect(status().isOk());
        request(admin, post(path(secondEvent) + "/close")).andExpect(status().isOk());
    }

    @Test
    void rejectsInvalidTransitionsUploadLimitsAndSchedule() throws Exception {
        Account host = host(admin());
        String url = path(create(host));
        request(host, post(url + "/close")).andExpect(status().isBadRequest())
                .andExpect(content().json("{\"message\":\"invalid event status transition\"}"));
        request(host, post(url + "/open")).andExpect(status().isOk());
        request(host, post(url + "/open")).andExpect(status().isBadRequest());
        request(host, json(post(EVENTS), Map.of("name", "Invalid", "eventDate", "2027-03-31",
                "uploadLimitPerGuest", 51))).andExpect(status().isBadRequest());
        request(host, json(patch(url), Map.of("uploadLimitPerGuest", 0))).andExpect(status().isBadRequest());
        request(host, json(post(EVENTS), Map.of("name", "Invalid", "eventDate", "2027-03-31",
                "opensAt", "2027-03-31T11:00:00Z", "closesAt", "2027-03-31T10:00:00Z")))
                .andExpect(status().isBadRequest());
        request(host, json(patch(url), Map.of("opensAt", "2027-03-31T11:00:00Z"))).andExpect(status().isOk());
        request(host, json(patch(url), Map.of("closesAt", "2027-03-31T12:00:00+01:00")))
                .andExpect(status().isBadRequest())
                .andExpect(content().json("{\"message\":\"closesAt must be after opensAt\"}"));
    }

    @Test
    void rejectsClientChangesToProtectedFields() throws Exception {
        Account admin = admin();
        Account host = host(admin);
        JsonNode event = create(host);
        var protectedFields = Map.of("owner", admin.id(), "ownerId", admin.id(), "publicSlug", "replacement",
                "createdAt", "2027-01-01T00:00:00Z", "status", "OPEN",
                "coverStorageId", "injected", "coverUrl", "https://example.test");
        for (var field : protectedFields.entrySet()) {
            request(host, json(patch(path(event)), Map.of(field.getKey(), field.getValue())))
                    .andExpect(status().isBadRequest());
        }
        assertThat(read(request(host, get(path(event))).andExpect(status().isOk()))).isEqualTo(event);
    }

    @Test
    void publicLookupReturnsExactlySixFieldsAndUnknownSlugReturns404() throws Exception {
        JsonNode event = create(host(admin()));
        mvc.perform(get("/api/public/events/{slug}", event.path("publicSlug").asText()))
                .andExpect(status().isOk()).andExpect(content().json("""
                        {"name":"Reception","eventDate":"2027-03-31","status":"DRAFT","uploadLimitPerGuest":15,
                         "greeting":null,"coverUrl":null}
                        """, org.springframework.test.json.JsonCompareMode.STRICT));
        mvc.perform(get("/api/public/events/unknown")).andExpect(status().isNotFound())
                .andExpect(content().json("{\"message\":\"event not found\"}"));
    }

    @Test
    void greetingIsTrimmedPreservedAsPlainTextAndCanBeCleared() throws Exception {
        Account host = host(admin());
        JsonNode event = create(host);
        String url = path(event);
        String greeting = "<b>Welcome</b>\nEnjoy!";
        request(host, json(patch(url), Map.of("greeting", "  " + greeting + "  ")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.greeting").value(greeting));
        request(host, json(patch(url), Map.of("name", "Updated")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.greeting").value(greeting));
        mvc.perform(get(publicPath(event))).andExpect(status().isOk()).andExpect(jsonPath("$.greeting").value(greeting));
        request(host, json(patch(url), Map.of("greeting", " \t ")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.greeting").isEmpty());
        request(host, json(patch(url), Map.of("greeting", "Welcome"))).andExpect(status().isOk());
        request(host, patch(url).contentType(MediaType.APPLICATION_JSON).content("{\"greeting\":null}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.greeting").isEmpty());
    }

    @Test
    void greetingRejectsNonTextAndMoreThan300Characters() throws Exception {
        Account host = host(admin());
        String url = path(create(host));
        String limit = "x".repeat(300);
        request(host, json(patch(url), Map.of("greeting", limit))).andExpect(status().isOk());
        request(host, json(patch(url), Map.of("greeting", limit + "x")))
                .andExpect(status().isBadRequest())
                .andExpect(content().json("{\"message\":\"greeting must contain at most 300 characters\"}"));
        request(host, json(patch(url), Map.of("greeting", 123))).andExpect(status().isBadRequest());
        request(host, get(url)).andExpect(status().isOk()).andExpect(jsonPath("$.greeting").value(limit));
    }

    @Test
    void ownerAndAdminCanReplaceAndDeleteCoverAndOldAssetsAreRemoved() throws Exception {
        Account admin = admin();
        Account host = host(admin);
        JsonNode event = create(host);
        String url = path(event);
        UUID id = UUID.fromString(event.path("id").asText());
        String firstUrl = read(request(host, cover(url).file(jpeg(1))).andExpect(status().isOk()))
                .path("coverUrl").asText();
        String firstId = events.findById(id).orElseThrow().getCoverStorageId();
        assertThat(firstId).startsWith("events/" + id + "/cover/");
        try (var data = storage.open(firstId, firstUrl)) {
            assertThat(data.readAllBytes()).isEqualTo(jpeg(1).getBytes());
        }
        mvc.perform(get(publicPath(event))).andExpect(status().isOk()).andExpect(jsonPath("$.coverUrl").value(firstUrl))
                .andExpect(jsonPath("$.coverStorageId").doesNotHaveJsonPath());

        String secondUrl = read(request(admin, cover(url).file(jpeg(2))).andExpect(status().isOk()))
                .path("coverUrl").asText();
        String secondId = events.findById(id).orElseThrow().getCoverStorageId();
        assertThat(secondUrl).isNotEqualTo(firstUrl);
        assertThatThrownBy(() -> storage.open(firstId, firstUrl)).isInstanceOf(NoSuchFileException.class);
        request(host, get(url)).andExpect(status().isOk()).andExpect(jsonPath("$.coverUrl").value(secondUrl));
        request(admin, delete(url + "/cover")).andExpect(status().isNoContent());
        request(host, delete(url + "/cover")).andExpect(status().isNoContent());
        assertThatThrownBy(() -> storage.open(secondId, secondUrl)).isInstanceOf(NoSuchFileException.class);
        assertThat(events.findById(id).orElseThrow().getCoverStorageId()).isNull();
        mvc.perform(get(publicPath(event))).andExpect(status().isOk()).andExpect(jsonPath("$.coverUrl").isEmpty());
    }

    @Test
    void invalidCoverFilesAreRejectedWithoutReplacingTheCurrentCover() throws Exception {
        Account host = host(admin());
        String url = path(create(host));
        String current = read(request(host, cover(url).file(jpeg(1))).andExpect(status().isOk()))
                .path("coverUrl").asText();
        request(host, cover(url).file(new MockMultipartFile("file", "fake.jpg", "image/jpeg", new byte[] {1})))
                .andExpect(status().isUnsupportedMediaType());
        request(host, cover(url).file(jpeg(1)).file(jpeg(2))).andExpect(status().isBadRequest());
        request(host, cover(url).file(new MockMultipartFile("file", new byte[8 * 1024 * 1024 + 1])))
                .andExpect(status().isPayloadTooLarge());
        request(host, get(url)).andExpect(status().isOk()).andExpect(jsonPath("$.coverUrl").value(current));
    }

    @Test
    void coverDoesNotEnterPhotoCollectionsOrConsumeQuota() throws Exception {
        Account host = host(admin());
        JsonNode event = create(host);
        String url = path(event);
        String publicUrl = publicPath(event);
        request(host, json(patch(url), Map.of("uploadLimitPerGuest", 1))).andExpect(status().isOk());
        request(host, post(url + "/open")).andExpect(status().isOk());
        request(host, cover(url).file(jpeg(1))).andExpect(status().isOk());
        mvc.perform(get(publicUrl + "/photos")).andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
        request(host, get(url + "/stats")).andExpect(status().isOk()).andExpect(jsonPath("$.photoCount").value(0));
        var pendingZip = request(host, get(url + "/photos.zip"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.request().asyncStarted())
                .andReturn();
        byte[] archive = mvc.perform(asyncDispatch(pendingZip)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();
        try (var zip = new ZipInputStream(new ByteArrayInputStream(archive))) {
            assertThat(zip.getNextEntry()).isNull();
        }
        String token = read(mvc.perform(json(post(publicUrl + "/guests"), Map.of("name", "Guest")))
                .andExpect(status().isCreated())).path("guestToken").asText();
        mvc.perform(multipart(publicUrl + "/photos").file(jpeg(2)).header("X-Guest-Token", token))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.remaining").value(0));
        request(host, cover(url).file(jpeg(3))).andExpect(status().isOk());
    }

    @Test
    void eventsRequireAuthentication() throws Exception {
        mvc.perform(get(EVENTS)).andExpect(status().isUnauthorized())
                .andExpect(content().json("{\"message\":\"authentication required\"}"));
        mvc.perform(json(post(EVENTS), EVENT)).andExpect(status().isUnauthorized());
    }

    private JsonNode create(Account user) throws Exception {
        return read(request(user, json(post(EVENTS), EVENT)).andExpect(status().isCreated()));
    }

    private JsonNode list(Account user) throws Exception {
        return read(request(user, get(EVENTS)).andExpect(status().isOk()));
    }

    private Account admin() throws Exception {
        return login("owner@example.test", "owner-password");
    }

    private Account host(Account admin) throws Exception {
        String email = UUID.randomUUID() + "@example.test";
        String password = "host-password";
        request(admin, json(post("/api/admin/hosts"), Map.of("email", email, "password", password)))
                .andExpect(status().isCreated());
        return login(email, password);
    }

    private Account login(String email, String password) throws Exception {
        JsonNode response = read(mvc.perform(json(post("/api/auth/login"), Map.of("email", email, "password", password)))
                .andExpect(status().isOk()));
        return new Account(response.path("user").path("id").asText(), response.path("token").asText());
    }

    private MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, Object body) throws Exception {
        return request.contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(body));
    }

    private ResultActions request(Account user, MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + user.token()));
    }

    private JsonNode read(ResultActions response) throws Exception {
        return mapper.readTree(response.andReturn().getResponse().getContentAsString());
    }

    private static String path(JsonNode event) {
        return EVENTS + "/" + event.path("id").asText();
    }

    private static String publicPath(JsonNode event) {
        return "/api/public/events/" + event.path("publicSlug").asText();
    }

    private static MockMultipartHttpServletRequestBuilder cover(String eventPath) {
        return multipart(HttpMethod.PUT, eventPath + "/cover");
    }

    private static MockMultipartFile jpeg(int marker) {
        return new MockMultipartFile("file", "photo.jpg", "image/jpeg",
                new byte[] {(byte) 0xff, (byte) 0xd8, (byte) 0xff, (byte) marker});
    }

    private record Account(String id, String token) {}
}
