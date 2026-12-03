package com.eventshare;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.eventshare.model.Event;
import com.eventshare.model.EventStatus;
import com.eventshare.model.PhotoStatus;
import com.eventshare.model.Role;
import com.eventshare.repository.EventRepository;
import com.eventshare.repository.GuestRepository;
import com.eventshare.repository.PhotoRepository;
import com.eventshare.repository.UserRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers
@ActiveProfiles("prod")
@AutoConfigureMockMvc
@Import(ProductionHardeningIntegrationTest.ErrorProbe.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.url=jdbc:postgresql://localhost/unused",
        "spring.datasource.username=test",
        "spring.datasource.password=test",
        "app.jwt.secret=integration-test-secret-at-least-32-bytes",
        "app.super-admin.email=owner@example.test",
        "app.super-admin.password=owner-password",
        "app.client-origin=https://client.example.test",
        "app.public-url=https://client.example.test",
        "app.photo.storage=stub",
        "RENDER=true",
        "app.trusted-proxy-cidrs=::1/128,10.0.0.0/8,172.64.0.0/13",
        "app.abuse.login-ip-limit=2",
        "app.abuse.login-email-limit=2",
        "app.abuse.registration-limit=6",
        "app.abuse.upload-limit=2",
        "app.abuse.event-guest-cap=3",
        "app.abuse.event-photo-cap=2"
})
class ProductionHardeningIntegrationTest {
    private static final byte[] JPEG = {(byte) 0xff, (byte) 0xd8, (byte) 0xff, (byte) 0xd9};

    @Container @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:18-alpine");

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @Autowired TestRestTemplate http;
    @Autowired Flyway flyway;
    @Autowired UserRepository users;
    @Autowired EventRepository events;
    @Autowired GuestRepository guests;
    @Autowired PhotoRepository photos;

    @Test
    void flywayMigratesEmptyDatabaseAndHibernateValidates() {
        assertThat(flyway.info().applied()).extracting(info -> info.getVersion().getVersion())
                .containsExactly("1", "2", "3", "4");
        assertThat(users.findByEmail("owner@example.test").orElseThrow().getTokenVersion()).isZero();
    }

    @Test
    void rateLimitsLoginByIpAndNormalizedEmailSeparately() throws Exception {
        String sidecar = "0:0:0:0:0:0:0:1";
        login(sidecar, "212.29.210.228, 172.68.192.235, 10.31.51.227", "owner@example.test", "owner-password")
                .andExpect(status().isOk());
        login(sidecar, "212.29.210.228, 172.70.242.3, 10.31.51.227", "other@example.test", "wrong")
                .andExpect(status().isUnauthorized());
        login(sidecar, "1.2.3.4, 212.29.210.228, 172.70.242.3, 10.31.51.227", "third@example.test", "wrong")
                .andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.message").value("too many login attempts; try again later"));
        login(sidecar, "192.0.2.10, 172.70.242.3, 10.31.51.227", "third@example.test", "wrong")
                .andExpect(status().isUnauthorized());

        login("192.0.2.11", "192.0.2.12", "  OWNER@EXAMPLE.TEST ", "wrong").andExpect(status().isUnauthorized());
        login("192.0.2.13", "192.0.2.12", "owner@example.test", "wrong").andExpect(status().isTooManyRequests());
        login("192.0.2.11", "192.0.2.14", "other@example.test", "wrong").andExpect(status().isUnauthorized());
        login("192.0.2.11", "192.0.2.15", "another@example.test", "wrong").andExpect(status().isTooManyRequests());
    }

    @Test
    void sharedIpCanRegisterManyGuestsBeforeRateLimit() throws Exception {
        Event first = event();
        Event second = event();
        for (int i = 0; i < 6; i++) {
            register(i < 3 ? first : second, "192.0.2.20").andExpect(status().isCreated());
        }
        register(event(), "192.0.2.20").andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.message").value("too many guest registrations; try again later"));
        register(event(), "192.0.2.21").andExpect(status().isCreated());
    }

    @Test
    void rateLimitsUploadsPerGuestToken() throws Exception {
        Event event = event();
        String first = token(event, "192.0.2.30");
        for (int i = 0; i < 2; i++) upload(event, first).andExpect(status().isCreated());
        upload(event, first).andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.message").value("too many photo uploads; try again later"));
        Event otherEvent = event();
        upload(otherEvent, token(otherEvent, "192.0.2.30")).andExpect(status().isCreated());
    }

    @Test
    void guestAndPhotoCapsHoldAcrossConcurrentRequests() throws Exception {
        Event event = event();
        String first = token(event, "192.0.2.40");
        String second = token(event, "192.0.2.40");
        assertThat(concurrent(() -> register(event, "192.0.2.40").andReturn().getResponse().getStatus()))
                .containsExactlyInAnyOrder(201, 409);
        register(event, "192.0.2.40").andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("event guest limit reached"));
        assertThat(guests.countByEventId(event.getId())).isEqualTo(3);

        String uploaded = upload(event, first).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        var photo = photos.findById(UUID.fromString(mapper.readTree(uploaded).path("id").asText())).orElseThrow();
        photo.setDeleted(true);
        photos.saveAndFlush(photo);
        assertThat(concurrent(() -> upload(event, first).andReturn().getResponse().getStatus(),
                () -> upload(event, second).andReturn().getResponse().getStatus())).containsExactlyInAnyOrder(201, 409);
        assertThat(photos.countByEventId(event.getId())).isEqualTo(2);
        assertThat(photos.countByEventIdAndStatusAndDeletedFalse(event.getId(), PhotoStatus.READY)).isEqualTo(1);
    }

    @Test
    void productionErrorsDoNotDiscloseInternalsAndIncludeSecurityHeaders() {
        var response = http.getForEntity("/api/public/error-probe?trace=true&message=true&errors=true", String.class);
        assertThat(response.getStatusCode().value()).isEqualTo(500);
        assertThat(response.getBody()).contains("\"status\":500")
                .doesNotContain("private test detail", "IllegalStateException", "\"trace\"", "\"message\"", "\"errors\"");
        assertThat(response.getHeaders().getFirst("X-Content-Type-Options")).isEqualTo("nosniff");
        assertThat(response.getHeaders().getFirst("X-Frame-Options")).isEqualTo("DENY");
        assertThat(response.getHeaders().getFirst("Content-Security-Policy")).isEqualTo("frame-ancestors 'none'");
        assertThat(response.getHeaders().getFirst("Referrer-Policy")).isEqualTo("no-referrer");
    }

    private Event event() {
        var event = new Event();
        event.setOwner(users.findAllByRoleOrderByEmailAsc(Role.SUPER_ADMIN).getFirst());
        event.setName("Hardening test");
        event.setEventDate(LocalDate.of(2027, 3, 31));
        event.setStatus(EventStatus.OPEN);
        return events.saveAndFlush(event);
    }

    private ResultActions login(String peer, String forwarded, String email, String password) throws Exception {
        return mvc.perform(post("/api/auth/login").with(request -> {
            request.setRemoteAddr(peer);
            return request;
        }).header("X-Forwarded-For", forwarded).contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(Map.of("email", email, "password", password))));
    }

    private ResultActions register(Event event, String ip) throws Exception {
        return mvc.perform(post(path(event) + "/guests").with(request -> {
            request.setRemoteAddr(ip);
            return request;
        }).contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Guest\"}"));
    }

    private String token(Event event, String ip) throws Exception {
        return mapper.readTree(register(event, ip).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString()).path("guestToken").asText();
    }

    private ResultActions upload(Event event, String token) throws Exception {
        return mvc.perform(multipart(path(event) + "/photos")
                .file(new MockMultipartFile("file", "test.jpg", "image/jpeg", JPEG)).header("X-Guest-Token", token));
    }

    private static String path(Event event) {
        return "/api/public/events/" + event.getPublicSlug();
    }

    private static List<Integer> concurrent(Callable<Integer> task) throws Exception {
        return concurrent(task, task);
    }

    private static List<Integer> concurrent(Callable<Integer> first, Callable<Integer> second) throws Exception {
        try (var executor = Executors.newFixedThreadPool(2)) {
            var a = executor.submit(first);
            var b = executor.submit(second);
            return List.of(a.get(15, TimeUnit.SECONDS), b.get(15, TimeUnit.SECONDS));
        }
    }

    @RestController
    static class ErrorProbe {
        @GetMapping("/api/public/error-probe")
        void error() {
            throw new IllegalStateException("private test detail");
        }
    }
}
