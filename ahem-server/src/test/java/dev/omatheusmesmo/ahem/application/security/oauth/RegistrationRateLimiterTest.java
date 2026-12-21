package dev.omatheusmesmo.ahem.application.security.oauth;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.support.MutableClock;

class RegistrationRateLimiterTest {

    @Test
    void enforcesPerMinuteLimitAndResetsAfterWindow() {
        MutableClock clock = new MutableClock();
        clock.fix(Instant.parse("2026-12-20T12:00:00Z"));
        OAuthServerConfig config = new OAuthServerConfig() {
            @Override
            public Duration codeTtl() {
                return Duration.ofMinutes(2);
            }

            @Override
            public Duration accessTokenTtl() {
                return Duration.ofMinutes(15);
            }

            @Override
            public Duration refreshTokenTtl() {
                return Duration.ofDays(30);
            }

            @Override
            public int registrationRateLimitPerMinute() {
                return 2;
            }

            @Override
            public boolean registrationEnabled() {
                return true;
            }
        };
        RegistrationRateLimiter limiter = new RegistrationRateLimiter(clock, config);

        assertTrue(limiter.tryAcquire("127.0.0.1"));
        assertTrue(limiter.tryAcquire("127.0.0.1"));
        assertFalse(limiter.tryAcquire("127.0.0.1"));
        assertTrue(limiter.tryAcquire("10.0.0.1"));

        clock.advance(Duration.ofSeconds(61));
        assertTrue(limiter.tryAcquire("127.0.0.1"));
    }
}
