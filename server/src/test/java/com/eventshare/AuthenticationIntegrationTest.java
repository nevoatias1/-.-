package com.eventshare;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers
@AutoConfigureMockMvc
@SpringBootTest(properties = {
        "app.jwt.secret=integration-test-secret-at-least-32-bytes",
        "app.super-admin.email=owner@example.test",
        "app.super-admin.password=owner-password",
        "app.client-origin=http://localhost:5173",
        "app.trusted-proxy-regex=10[.]0[.]0[.]1",
        "app.abuse.login-ip-limit=100",
        "app.abuse.login-email-limit=100"
})
class AuthenticationIntegrationTest {
    private static final String ADMIN_EMAIL = "owner@example.test";
    private static final String ADMIN_PASSWORD = "owner-password";
    private static final String HOST_PASSWORD = "host-password";
    private static final String INVALID = "{\"message\":\"invalid credentials\"}";
    private static final String UNAUTHORIZED = "{\"message\":\"authentication required\"}";
    private static final String CLIENT_IP_DEBUG = "/api/admin/debug/client-ip";

    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine");

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;

    @Test
    void logsInAndReturnsCurrentUserWithoutPasswordHash() throws Exception {
        JsonNode login = mapper.readTree(login(" OWNER@EXAMPLE.TEST ", ADMIN_PASSWORD)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.email").value(ADMIN_EMAIL))
                .andExpect(jsonPath("$.user.role").value("SUPER_ADMIN"))
                .andExpect(jsonPath("$.user.passwordHash").doesNotExist())
                .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE))
                .andReturn().getResponse().getContentAsString());

        mvc.perform(get("/api/auth/me").header(HttpHeaders.AUTHORIZATION, bearer(login)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(login.path("user").path("id").asText()))
                .andExpect(jsonPath("$.email").value(ADMIN_EMAIL))
                .andExpect(jsonPath("$.role").value("SUPER_ADMIN"))
                .andExpect(jsonPath("$.name").doesNotExist())
                .andExpect(jsonPath("$.passwordHash").doesNotExist());
    }

    @Test
    void wrongPasswordAndUnknownEmailHaveIdenticalResponses() throws Exception {
        login(ADMIN_EMAIL, "wrong-password")
                .andExpect(status().isUnauthorized()).andExpect(content().json(INVALID));
        login("unknown@example.test", ADMIN_PASSWORD)
                .andExpect(status().isUnauthorized()).andExpect(content().json(INVALID));
    }

    @Test
    void adminCanCreateListDisableAndReenableHosts() throws Exception {
        JsonNode admin = authenticated(ADMIN_EMAIL, ADMIN_PASSWORD);
        String email = "lifecycle@example.test";
        JsonNode host = mapper.readTree(createHost(admin, email, HOST_PASSWORD)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.role").value("HOST"))
                .andExpect(jsonPath("$.enabled").value(true))
                .andExpect(jsonPath("$.passwordHash").doesNotExist())
                .andReturn().getResponse().getContentAsString());

        JsonNode hosts = mapper.readTree(mvc.perform(get("/api/admin/hosts")
                        .header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(hosts).contains(host);
        assertThat(hosts).allSatisfy(user -> {
            assertThat(user.path("role").asText()).isEqualTo("HOST");
            assertThat(user.has("passwordHash")).isFalse();
        });

        JsonNode hostLogin = authenticated(email, HOST_PASSWORD);
        String hostId = host.path("id").asText();
        setEnabled(admin, hostId, false).andExpect(status().isOk()).andExpect(jsonPath("$.enabled").value(false));
        login(email, HOST_PASSWORD).andExpect(status().isUnauthorized()).andExpect(content().json(INVALID));
        mvc.perform(get("/api/auth/me").header(HttpHeaders.AUTHORIZATION, bearer(hostLogin)))
                .andExpect(status().isUnauthorized()).andExpect(content().json(UNAUTHORIZED));

        setEnabled(admin, hostId, true).andExpect(status().isOk()).andExpect(jsonPath("$.enabled").value(true));
        mvc.perform(get("/api/auth/me").header(HttpHeaders.AUTHORIZATION, bearer(hostLogin)))
                .andExpect(status().isUnauthorized()).andExpect(content().json(UNAUTHORIZED));
        JsonNode newLogin = authenticated(email, HOST_PASSWORD);
        mvc.perform(get("/api/auth/me").header(HttpHeaders.AUTHORIZATION, bearer(newLogin)))
                .andExpect(status().isOk());
    }

    @Test
    void adminRoutesRequireSuperAdmin() throws Exception {
        JsonNode admin = authenticated(ADMIN_EMAIL, ADMIN_PASSWORD);
        String email = "permissions@example.test";
        createHost(admin, email, HOST_PASSWORD).andExpect(status().isCreated());
        JsonNode host = authenticated(email, HOST_PASSWORD);
        mvc.perform(get("/api/admin/hosts"))
                .andExpect(status().isUnauthorized()).andExpect(content().json(UNAUTHORIZED));
        mvc.perform(get("/api/admin/hosts").header(HttpHeaders.AUTHORIZATION, bearer(host)))
                .andExpect(status().isForbidden()).andExpect(content().json("{\"message\":\"access denied\"}"));
        createHost(host, "denied@example.test", HOST_PASSWORD).andExpect(status().isForbidden());
        setEnabled(host, host.path("user").path("id").asText(), false).andExpect(status().isForbidden());
    }

    @Test
    void clientIpDebugRequiresSuperAdmin() throws Exception {
        mvc.perform(get(CLIENT_IP_DEBUG)).andExpect(status().isUnauthorized())
                .andExpect(content().json(UNAUTHORIZED));

        JsonNode admin = authenticated(ADMIN_EMAIL, ADMIN_PASSWORD);
        String email = "debug-permissions@example.test";
        createHost(admin, email, HOST_PASSWORD).andExpect(status().isCreated());
        JsonNode host = authenticated(email, HOST_PASSWORD);
        mvc.perform(get(CLIENT_IP_DEBUG).header(HttpHeaders.AUTHORIZATION, bearer(host)))
                .andExpect(status().isForbidden()).andExpect(content().json("{\"message\":\"access denied\"}"));
    }

    @Test
    void superAdminCanInspectSocketPeerAndForwardedHeaderValues() throws Exception {
        JsonNode admin = authenticated(ADMIN_EMAIL, ADMIN_PASSWORD);
        mvc.perform(get(CLIENT_IP_DEBUG).header(HttpHeaders.AUTHORIZATION, bearer(admin))
                        .header("X-Forwarded-For", "203.0.113.5, 203.0.113.6", "192.0.2.10")
                        .with(request -> {
                            request.setRemoteAddr("10.0.0.1");
                            return request;
                        }))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(content().json("""
                        {"remoteAddr":"10.0.0.1","xForwardedFor":["203.0.113.5, 203.0.113.6","192.0.2.10"],
                         "resolvedClientIp":"192.0.2.10"}
                        """));
    }

    @Test
    void rejectsDuplicateEmailAndShortPassword() throws Exception {
        JsonNode admin = authenticated(ADMIN_EMAIL, ADMIN_PASSWORD);
        createHost(admin, "duplicate@example.test", HOST_PASSWORD).andExpect(status().isCreated());
        createHost(admin, "DUPLICATE@example.test", HOST_PASSWORD)
                .andExpect(status().isBadRequest()).andExpect(content().json("{\"message\":\"email already in use\"}"));
        createHost(admin, "short@example.test", "short")
                .andExpect(status().isBadRequest())
                .andExpect(content().json("{\"message\":\"password must be at least 8 characters\"}"));
    }

    @Test
    void superAdminCannotBeDisabledThroughHostEndpoint() throws Exception {
        JsonNode admin = authenticated(ADMIN_EMAIL, ADMIN_PASSWORD);
        setEnabled(admin, admin.path("user").path("id").asText(), false)
                .andExpect(status().isNotFound()).andExpect(content().json("{\"message\":\"host not found\"}"));
    }

    @Test
    void publicRoutesAndCorsWorkWithoutAuthentication() throws Exception {
        mvc.perform(get("/api/health").header(HttpHeaders.AUTHORIZATION, "Bearer invalid"))
                .andExpect(status().isOk()).andExpect(content().json("{\"status\":\"OK\"}"));
        mvc.perform(get("/api/public/reserved")).andExpect(status().isNotFound())
                .andExpect(content().json("{\"message\":\"not found\"}"));
        mvc.perform(get("/api/auth/me").header(HttpHeaders.AUTHORIZATION, "Bearer invalid"))
                .andExpect(status().isUnauthorized()).andExpect(content().json(UNAUTHORIZED));
        mvc.perform(options("/api/admin/hosts")
                        .header(HttpHeaders.ORIGIN, "http://localhost:5173")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "authorization,content-type"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "http://localhost:5173"));
        mvc.perform(get("/api/health").header(HttpHeaders.ORIGIN, "https://unlisted.example.test"))
                .andExpect(status().isForbidden()).andExpect(content().json("{\"message\":\"access denied\"}"));
    }

    private ResultActions login(String email, String password) throws Exception {
        return mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(Map.of("email", email, "password", password))));
    }

    private JsonNode authenticated(String email, String password) throws Exception {
        return mapper.readTree(login(email, password).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
    }

    private ResultActions createHost(JsonNode login, String email, String password) throws Exception {
        return mvc.perform(post("/api/admin/hosts").header(HttpHeaders.AUTHORIZATION, bearer(login))
                .contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(Map.of("email", email, "password", password))));
    }

    private ResultActions setEnabled(JsonNode login, String id, boolean enabled) throws Exception {
        return mvc.perform(patch("/api/admin/hosts/{id}/enabled", id)
                .header(HttpHeaders.AUTHORIZATION, bearer(login)).contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(Map.of("enabled", enabled))));
    }

    private static String bearer(JsonNode login) {
        String token = login.path("token").asText();
        assertThat(token).isNotBlank();
        return "Bearer " + token;
    }
}
