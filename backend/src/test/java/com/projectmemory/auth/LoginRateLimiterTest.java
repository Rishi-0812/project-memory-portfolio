package com.projectmemory.auth;

import java.time.Clock;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class LoginRateLimiterTest {

    @Test
    void limitsBothEmailAndSourceAndResetsAfterWindow() {
        Instant start = Instant.parse("2026-01-01T00:00:00Z");
        var now = new AtomicReference<>(start);
        Clock clock = mock(Clock.class);
        when(clock.instant()).thenAnswer(ignored -> now.get());
        var limiter = new LoginRateLimiter(clock);
        for (int i = 0; i < 5; i++) {
            assertThat(limiter.allow("source-" + i, "one@example.test")).isTrue();
        }
        assertThat(limiter.allow("new-source", "one@example.test")).isFalse();
        for (int i = 0; i < 10; i++) {
            assertThat(limiter.allow("one-source", "user-" + i + "@example.test")).isTrue();
        }
        assertThat(limiter.allow("one-source", "another@example.test")).isFalse();

        now.set(start.plusSeconds(601));
        assertThat(limiter.allow("one-source", "one@example.test")).isTrue();
    }
}
