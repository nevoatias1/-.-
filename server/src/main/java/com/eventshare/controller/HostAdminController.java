package com.eventshare.controller;

import com.eventshare.model.Role;
import com.eventshare.model.User;
import com.eventshare.repository.UserRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/admin/hosts")
public class HostAdminController {
    private final UserRepository users;
    private final PasswordEncoder passwords;

    public HostAdminController(UserRepository users, PasswordEncoder passwords) {
        this.users = users;
        this.passwords = passwords;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public HostResponse create(@Valid @RequestBody CreateHostRequest request) {
        String email = User.normalizeEmail(request.email());
        String password = request.password();
        if (password == null || password.isBlank() || password.codePointCount(0, password.length()) < 8) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "password must be at least 8 characters");
        }
        if (password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "password must be at most 72 UTF-8 bytes");
        }
        if (users.existsByEmailIgnoreCase(email)) {
            throw duplicateEmail();
        }

        User host = new User();
        host.setEmail(email);
        host.setPasswordHash(passwords.encode(password));
        host.setRole(Role.HOST);
        try {
            return HostResponse.from(users.saveAndFlush(host));
        } catch (DataIntegrityViolationException ex) {
            // The unique constraint also covers requests that race past the existence check.
            if (ex.getMostSpecificCause() instanceof SQLException sql && "23505".equals(sql.getSQLState())) {
                throw duplicateEmail();
            }
            throw ex;
        }
    }

    @GetMapping
    public List<HostResponse> list() {
        return users.findAllByRoleOrderByEmailAsc(Role.HOST).stream().map(HostResponse::from).toList();
    }

    @PatchMapping("/{id}/enabled")
    @Transactional
    public HostResponse setEnabled(@PathVariable UUID id, @Valid @RequestBody SetEnabledRequest request) {
        User host = users.findForUpdateByIdAndRole(id, Role.HOST)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "host not found"));
        host.setEnabled(request.enabled());
        return HostResponse.from(host);
    }

    private static ResponseStatusException duplicateEmail() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, "email already in use");
    }

    public record CreateHostRequest(@NotBlank @Email @Size(max = 320) String email, String password) {
        @Override
        public String toString() {
            return "CreateHostRequest";
        }
    }
    public record SetEnabledRequest(@NotNull Boolean enabled) {}
    public record HostResponse(UUID id, String email, Role role, boolean enabled) {
        static HostResponse from(User host) {
            return new HostResponse(host.getId(), host.getEmail(), host.getRole(), host.isEnabled());
        }
    }
}
