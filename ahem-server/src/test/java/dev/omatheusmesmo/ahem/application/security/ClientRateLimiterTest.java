package dev.omatheusmesmo.ahem.application.security;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.support.MutableClock;

class ClientRateLimiterTest {

    @Test
    void enforcesPerAddressLimitAndBoundsMemory() {
        MutableClock clock = new MutableClock();
        clock.fix(Instant.parse("2026-01-01T12:00:00Z"));
        ClientRateLimiter limiter = new ClientRateLimiter(clock);

        assertTrue(limiter.tryAcquire("login", "10.0.0.1", 2));
        assertTrue(limiter.tryAcquire("login", "10.0.0.1", 2));
        assertFalse(limiter.tryAcquire("login", "10.0.0.1", 2));
        assertTrue(limiter.tryAcquire("login", "10.0.0.2", 2));

        clock.advance(Duration.ofSeconds(61));
        assertTrue(limiter.tryAcquire("login", "10.0.0.1", 2));

        for (int i = 0; i < ClientRateLimiter.MAX_TRACKED_KEYS + 50; i++) {
            limiter.tryAcquire("login", "192.0.2." + i, 5);
        }
        assertTrue(limiter.trackedCount() <= ClientRateLimiter.MAX_TRACKED_KEYS);
    }
}
