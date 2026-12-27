package com.projectmemory.auth;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

import org.springframework.stereotype.Component;

@Component
public class LoginRateLimiter {

    public static final long RETRY_AFTER_SECONDS = 600;
    private static final Duration WINDOW = Duration.ofSeconds(RETRY_AFTER_SECONDS);
    private static final int MAX_SOURCE_ATTEMPTS = 10;
    private static final int MAX_EMAIL_ATTEMPTS = 5;
    private static final int MAX_KEYS = 10_000;

    private final Clock clock;
    private final Map<String, WindowState> sources = new HashMap<>();
    private final Map<String, WindowState> emails = new HashMap<>();

    public LoginRateLimiter() {
        this(Clock.systemUTC());
    }

    LoginRateLimiter(Clock clock) {
        this.clock = clock;
    }

    public synchronized boolean allow(String remoteAddress, String normalizedEmail) {
        Instant now = clock.instant();
        String source = remoteAddress == null ? "unknown" : remoteAddress;
        if (!canConsume(sources, source, MAX_SOURCE_ATTEMPTS, now)
                || !canConsume(emails, normalizedEmail, MAX_EMAIL_ATTEMPTS, now)) {
            return false;
        }
        consume(sources, source, now);
        consume(emails, normalizedEmail, now);
        return true;
    }

    private boolean canConsume(Map<String, WindowState> windows, String key, int limit, Instant now) {
        WindowState current = windows.get(key);
        if (current != null && now.isBefore(current.expiresAt())) {
            return current.attempts() < limit;
        }
        if (current == null && windows.size() >= MAX_KEYS) {
            windows.entrySet().removeIf(entry -> !now.isBefore(entry.getValue().expiresAt()));
        }
        return current != null || windows.size() < MAX_KEYS;
    }

    private void consume(Map<String, WindowState> windows, String key, Instant now) {
        WindowState current = windows.get(key);
        windows.put(key, current == null || !now.isBefore(current.expiresAt())
                ? new WindowState(now.plus(WINDOW), 1)
                : new WindowState(current.expiresAt(), current.attempts() + 1));
    }

    private record WindowState(Instant expiresAt, int attempts) {
    }
}
