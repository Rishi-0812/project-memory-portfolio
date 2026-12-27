package com.projectmemory.auth;

import java.time.Clock;
import java.time.Instant;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RegistrationRateLimiterTest {

    @Test
    void limitsOneAddressAndResetsAfterTheWindow() {
        Clock clock = mock(Clock.class);
        Instant start = Instant.parse("2026-01-01T00:00:00Z");
        when(clock.instant()).thenReturn(start);
        RegistrationRateLimiter limiter = new RegistrationRateLimiter(clock);

        for (int attempt = 0; attempt < RegistrationRateLimiter.MAX_ATTEMPTS; attempt++) {
            assertThat(limiter.allow("127.0.0.1")).isTrue();
        }
        assertThat(limiter.allow("127.0.0.1")).isFalse();
        assertThat(limiter.allow("127.0.0.2")).isTrue();

        when(clock.instant()).thenReturn(start.plusSeconds(RegistrationRateLimiter.RETRY_AFTER_SECONDS));
        assertThat(limiter.allow("127.0.0.1")).isTrue();
    }
}
