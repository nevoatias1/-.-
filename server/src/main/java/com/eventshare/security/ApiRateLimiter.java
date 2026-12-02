package com.eventshare.security;

import com.eventshare.config.AbuseLimits;
import com.eventshare.model.User;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
@EnableConfigurationProperties(AbuseLimits.class)
public class ApiRateLimiter {
    private final ClientIp clientIp;
    private final Window loginIp;
    private final Window loginEmail;
    private final Window registration;
    private final Window upload;

    public ApiRateLimiter(ClientIp clientIp, AbuseLimits limits) {
        this.clientIp = clientIp;
        loginIp = new Window(limits.loginIpLimit(), limits.loginWindow(), "LOGIN_RATE_WINDOW");
        loginEmail = new Window(limits.loginEmailLimit(), limits.loginWindow(), "LOGIN_RATE_WINDOW");
        registration = new Window(limits.registrationLimit(), limits.registrationWindow(), "GUEST_REGISTRATION_RATE_WINDOW");
        upload = new Window(limits.uploadLimit(), limits.uploadWindow(), "PHOTO_UPLOAD_RATE_WINDOW");
    }

    public void login(HttpServletRequest request, String email) {
        check(loginIp, clientIp.resolve(request), "too many login attempts; try again later");
        if (email != null && email.length() <= 320 && !email.isBlank()) {
            check(loginEmail, User.normalizeEmail(email), "too many login attempts; try again later");
        }
    }

    public void registration(HttpServletRequest request) {
        check(registration, clientIp.resolve(request), "too many guest registrations; try again later");
    }

    public void upload(String guestToken) {
        check(upload, guestToken, "too many photo uploads; try again later");
    }

    private static void check(Window window, String key, String message) {
        if (!window.take(key)) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, message);
    }

    private static final class Window {
        private static final int MAX_KEYS = 100_000;
        private final int limit;
        private final long duration;
        private final Map<String, Bucket> buckets = new HashMap<>();
        private long sweepAt = System.nanoTime();

        Window(int limit, Duration duration, String setting) {
            if (duration == null || duration.isZero() || duration.isNegative() || duration.compareTo(Duration.ofDays(1)) > 0) {
                throw new IllegalStateException(setting + " must be positive and at most one day");
            }
            this.limit = limit;
            this.duration = duration.toNanos();
        }

        synchronized boolean take(String key) {
            long now = System.nanoTime();
            if (now - sweepAt >= 0) {
                buckets.values().removeIf(bucket -> now - bucket.expiresAt >= 0);
                sweepAt = now + Math.min(duration, Duration.ofSeconds(30).toNanos());
            }
            Bucket bucket = buckets.get(key);
            if (bucket == null || now - bucket.expiresAt >= 0) {
                if (bucket == null && buckets.size() >= MAX_KEYS) return false;
                bucket = new Bucket(now + duration);
                buckets.put(key, bucket);
            }
            if (bucket.count >= limit) return false;
            bucket.count++;
            return true;
        }
    }

    private static final class Bucket {
        private final long expiresAt;
        private int count;

        Bucket(long expiresAt) {
            this.expiresAt = expiresAt;
        }
    }
}
