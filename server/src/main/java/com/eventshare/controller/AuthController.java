package com.eventshare.controller;

import com.eventshare.model.User;
import com.eventshare.repository.UserRepository;
import com.eventshare.security.CurrentUser;
import com.eventshare.security.ApiRateLimiter;
import com.eventshare.security.JwtService;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/auth")
public class AuthController {
    private final UserRepository users;
    private final PasswordEncoder passwords;
    private final JwtService jwt;
    private final ApiRateLimiter limits;
    private final String dummyHash;

    public AuthController(UserRepository users, PasswordEncoder passwords, JwtService jwt, ApiRateLimiter limits) {
        this.users = users;
        this.passwords = passwords;
        this.jwt = jwt;
        this.limits = limits;
        this.dummyHash = passwords.encode(UUID.randomUUID().toString());
    }

    @PostMapping("/login")
    public LoginResponse login(@RequestBody LoginRequest request, HttpServletRequest servletRequest) {
        limits.login(servletRequest, request.email());
        if (request.email() == null || request.email().isBlank() || request.password() == null
                || request.password().getBytes(StandardCharsets.UTF_8).length > 72) {
            throw invalidCredentials();
        }
        User user = users.findByEmail(User.normalizeEmail(request.email())).orElse(null);
        // Do comparable password work for unknown emails and disabled users.
        boolean matches = passwords.matches(request.password(), user == null ? dummyHash : user.getPasswordHash());
        if (!matches || user == null || !user.isEnabled()) {
            throw invalidCredentials();
        }

        CurrentUser currentUser = CurrentUser.from(user);
        return new LoginResponse(jwt.issue(user), currentUser);
    }

    @GetMapping("/me")
    public CurrentUser me(@AuthenticationPrincipal CurrentUser user) {
        return user;
    }

    private static ResponseStatusException invalidCredentials() {
        return new ResponseStatusException(HttpStatus.UNAUTHORIZED, "invalid credentials");
    }

    public record LoginRequest(String email, String password) {
        @Override
        public String toString() {
            return "LoginRequest";
        }
    }

    public record LoginResponse(String token, CurrentUser user) {
        @Override
        public String toString() {
            return "LoginResponse";
        }
    }
}
