package com.projectmemory.auth;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

import org.springframework.stereotype.Component;

@Component
public class RegistrationRateLimiter {

    static final int MAX_ATTEMPTS = 10;
    static final long RETRY_AFTER_SECONDS = 600;
    private static final int MAX_ADDRESSES = 10_000;
    private static final Duration WINDOW = Duration.ofSeconds(RETRY_AFTER_SECONDS);

    private final Clock clock;
    private final Map<String, WindowState> windows = new HashMap<>();

    public RegistrationRateLimiter() {
        this(Clock.systemUTC());
    }

    RegistrationRateLimiter(Clock clock) {
        this.clock = clock;
    }

    public synchronized boolean allow(String remoteAddress) {
        String key = remoteAddress == null ? "unknown" : remoteAddress;
        Instant now = clock.instant();
        WindowState current = windows.get(key);

        if (current == null || !now.isBefore(current.expiresAt())) {
            if (current == null && windows.size() >= MAX_ADDRESSES) {
                windows.entrySet().removeIf(entry -> !now.isBefore(entry.getValue().expiresAt()));
                if (windows.size() >= MAX_ADDRESSES) {
                    return false;
                }
            }
            windows.put(key, new WindowState(now.plus(WINDOW), 1));
            return true;
        }

        if (current.attempts() >= MAX_ATTEMPTS) {
            return false;
        }
        windows.put(key, new WindowState(current.expiresAt(), current.attempts() + 1));
        return true;
    }

    private record WindowState(Instant expiresAt, int attempts) {
    }
}
