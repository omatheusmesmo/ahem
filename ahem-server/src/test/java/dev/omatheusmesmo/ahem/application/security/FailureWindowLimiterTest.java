package dev.omatheusmesmo.ahem.application.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.application.security.FailureWindowLimiter.Key;
import dev.omatheusmesmo.ahem.application.security.FailureWindowLimiter.Limit;
import dev.omatheusmesmo.ahem.support.MutableClock;

class FailureWindowLimiterTest {

    private static final Limit THREE_IN_FIVE_MINUTES = new Limit(3, Duration.ofMinutes(5));
    private static final Instant START = Instant.parse("2026-01-01T12:00:00Z");

    @Test
    void refusesAKeyForAFullWindowAfterTheLimitIsReached() {
        MutableClock clock = clockAt(START);
        FailureWindowLimiter limiter = new FailureWindowLimiter(clock);
        Key key = new Key("password", "admin", "10.0.0.1");

        assertEquals(1, limiter.recordFailure(key, THREE_IN_FIVE_MINUTES));
        assertEquals(2, limiter.recordFailure(key, THREE_IN_FIVE_MINUTES));
        assertFalse(limiter.isBlocked(key, THREE_IN_FIVE_MINUTES));
        assertEquals(3, limiter.recordFailure(key, THREE_IN_FIVE_MINUTES));
        assertTrue(limiter.isBlocked(key, THREE_IN_FIVE_MINUTES));

        clock.advance(Duration.ofMinutes(4));
        assertTrue(limiter.isBlocked(key, THREE_IN_FIVE_MINUTES));

        clock.advance(Duration.ofMinutes(1));
        assertFalse(limiter.isBlocked(key, THREE_IN_FIVE_MINUTES));
    }

    @Test
    void anExpiredRefusalStartsANewWindowWithTheNextFailure() {
        MutableClock clock = clockAt(START);
        FailureWindowLimiter limiter = new FailureWindowLimiter(clock);
        Key key = new Key("password", "admin", "10.0.0.1");
        for (int attempt = 0; attempt < 3; attempt++) {
            limiter.recordFailure(key, THREE_IN_FIVE_MINUTES);
        }
        clock.advance(Duration.ofMinutes(6));

        assertEquals(1, limiter.recordFailure(key, THREE_IN_FIVE_MINUTES));
        assertFalse(limiter.isBlocked(key, THREE_IN_FIVE_MINUTES));
        assertEquals(2, limiter.recordFailure(key, THREE_IN_FIVE_MINUTES));
        assertFalse(limiter.isBlocked(key, THREE_IN_FIVE_MINUTES));
    }

    @Test
    void failuresOutsideTheWindowDoNotAddUp() {
        MutableClock clock = clockAt(START);
        FailureWindowLimiter limiter = new FailureWindowLimiter(clock);
        Key key = new Key("password", "admin", "10.0.0.1");
        limiter.recordFailure(key, THREE_IN_FIVE_MINUTES);
        limiter.recordFailure(key, THREE_IN_FIVE_MINUTES);
        clock.advance(Duration.ofMinutes(6));

        assertEquals(1, limiter.recordFailure(key, THREE_IN_FIVE_MINUTES));
        assertFalse(limiter.isBlocked(key, THREE_IN_FIVE_MINUTES));
    }

    @Test
    void keysAndScopesAreIndependent() {
        MutableClock clock = clockAt(START);
        FailureWindowLimiter limiter = new FailureWindowLimiter(clock);
        Key blocked = new Key("password", "admin", "10.0.0.1");
        for (int attempt = 0; attempt < 3; attempt++) {
            limiter.recordFailure(blocked, THREE_IN_FIVE_MINUTES);
        }

        assertTrue(limiter.isBlocked(blocked, THREE_IN_FIVE_MINUTES));
        assertFalse(limiter.isBlocked(new Key("password", "admin", "10.0.0.2"), THREE_IN_FIVE_MINUTES));
        assertFalse(limiter.isBlocked(new Key("password", "other", "10.0.0.1"), THREE_IN_FIVE_MINUTES));
        assertFalse(limiter.isBlocked(new Key("rest-step-up", "admin", "10.0.0.1"), THREE_IN_FIVE_MINUTES));
    }

    @Test
    void resetForgetsTheFailuresOfAKey() {
        MutableClock clock = clockAt(START);
        FailureWindowLimiter limiter = new FailureWindowLimiter(clock);
        Key key = new Key("rest-step-up", "api-key:1", null);
        for (int attempt = 0; attempt < 3; attempt++) {
            limiter.recordFailure(key, THREE_IN_FIVE_MINUTES);
        }

        limiter.reset(key);

        assertFalse(limiter.isBlocked(key, THREE_IN_FIVE_MINUTES));
        assertEquals(1, limiter.recordFailure(key, THREE_IN_FIVE_MINUTES));
    }

    @Test
    void staysBoundedAndKeepsBlockedKeysWhenFloodedWithNewKeys() {
        MutableClock clock = clockAt(START);
        FailureWindowLimiter limiter = new FailureWindowLimiter(clock);
        Key blocked = new Key("password", "admin", "10.0.0.1");
        for (int attempt = 0; attempt < 3; attempt++) {
            limiter.recordFailure(blocked, THREE_IN_FIVE_MINUTES);
        }

        for (int i = 0; i < FailureWindowLimiter.MAX_TRACKED_KEYS + 100; i++) {
            limiter.recordFailure(new Key("password", "user-" + i, "192.0.2.1"), THREE_IN_FIVE_MINUTES);
        }

        assertTrue(limiter.trackedCount() <= FailureWindowLimiter.MAX_TRACKED_KEYS);
        assertTrue(limiter.isBlocked(blocked, THREE_IN_FIVE_MINUTES));
    }

    @Test
    void isBlockedAppliesTheLimitThatIsGivenToIt() {
        MutableClock clock = clockAt(START);
        FailureWindowLimiter limiter = new FailureWindowLimiter(clock);
        Key key = new Key("password", "admin", "10.0.0.1");
        for (int attempt = 0; attempt < 3; attempt++) {
            limiter.recordFailure(key, THREE_IN_FIVE_MINUTES);
        }

        assertTrue(limiter.isBlocked(key, new Limit(2, Duration.ofMinutes(5))));
        assertFalse(limiter.isBlocked(key, new Limit(5, Duration.ofMinutes(5))));
    }

    @Test
    void expiredWindowsAreDroppedBeforeAnyLiveWindowIsEvicted() {
        MutableClock clock = clockAt(START);
        FailureWindowLimiter limiter = new FailureWindowLimiter(clock);
        limiter.recordFailure(new Key("password", "stale", "10.0.0.1"), THREE_IN_FIVE_MINUTES);
        clock.advance(Duration.ofMinutes(4));
        Key live = new Key("password", "live-0", "10.0.0.2");
        limiter.recordFailure(live, THREE_IN_FIVE_MINUTES);
        for (int i = 1; i < FailureWindowLimiter.MAX_TRACKED_KEYS - 1; i++) {
            limiter.recordFailure(new Key("password", "live-" + i, "10.0.0.2"), THREE_IN_FIVE_MINUTES);
        }
        assertEquals(FailureWindowLimiter.MAX_TRACKED_KEYS, limiter.trackedCount());

        clock.advance(Duration.ofMinutes(2));

        assertEquals(1, limiter.recordFailure(new Key("password", "newcomer", "10.0.0.3"), THREE_IN_FIVE_MINUTES));
        assertEquals(2, limiter.recordFailure(live, THREE_IN_FIVE_MINUTES));
        assertEquals(FailureWindowLimiter.MAX_TRACKED_KEYS, limiter.trackedCount());
    }

    @Test
    void whenFullTheOldestCountingWindowIsEvictedBeforeABlockingOne() {
        MutableClock clock = clockAt(START);
        FailureWindowLimiter limiter = new FailureWindowLimiter(clock);
        Key blocked = new Key("password", "admin", "10.0.0.1");
        for (int attempt = 0; attempt < 3; attempt++) {
            limiter.recordFailure(blocked, THREE_IN_FIVE_MINUTES);
        }
        Key oldest = new Key("password", "counting-0", "192.0.2.1");
        limiter.recordFailure(oldest, THREE_IN_FIVE_MINUTES);
        for (int i = 1; i < FailureWindowLimiter.MAX_TRACKED_KEYS - 1; i++) {
            limiter.recordFailure(new Key("password", "counting-" + i, "192.0.2.1"), THREE_IN_FIVE_MINUTES);
        }
        assertEquals(FailureWindowLimiter.MAX_TRACKED_KEYS, limiter.trackedCount());

        limiter.recordFailure(new Key("password", "newcomer", "192.0.2.2"), THREE_IN_FIVE_MINUTES);

        assertEquals(FailureWindowLimiter.MAX_TRACKED_KEYS, limiter.trackedCount());
        assertTrue(limiter.isBlocked(blocked, THREE_IN_FIVE_MINUTES));
        assertEquals(1, limiter.recordFailure(oldest, THREE_IN_FIVE_MINUTES));
    }

    @Test
    void whenOnlyRefusalsRemainTheOldestRefusalIsEvicted() {
        MutableClock clock = clockAt(START);
        FailureWindowLimiter limiter = new FailureWindowLimiter(clock);
        for (int i = 0; i < FailureWindowLimiter.MAX_TRACKED_KEYS; i++) {
            Key key = new Key("password", "blocked-" + i, "192.0.2.1");
            for (int attempt = 0; attempt < 3; attempt++) {
                limiter.recordFailure(key, THREE_IN_FIVE_MINUTES);
            }
        }
        assertEquals(FailureWindowLimiter.MAX_TRACKED_KEYS, limiter.trackedCount());

        limiter.recordFailure(new Key("password", "newcomer", "192.0.2.2"), THREE_IN_FIVE_MINUTES);

        assertEquals(FailureWindowLimiter.MAX_TRACKED_KEYS, limiter.trackedCount());
        assertFalse(limiter.isBlocked(new Key("password", "blocked-0", "192.0.2.1"), THREE_IN_FIVE_MINUTES));
        assertTrue(limiter.isBlocked(
                new Key("password", "blocked-" + (FailureWindowLimiter.MAX_TRACKED_KEYS - 1), "192.0.2.1"),
                THREE_IN_FIVE_MINUTES));
    }

    private static MutableClock clockAt(Instant instant) {
        MutableClock clock = new MutableClock();
        clock.fix(instant);
        return clock;
    }
}
