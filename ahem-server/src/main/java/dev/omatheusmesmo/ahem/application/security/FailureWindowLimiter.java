package dev.omatheusmesmo.ahem.application.security;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

import jakarta.enterprise.context.ApplicationScoped;

/**
 * Bounded in-memory count of failed attempts per key. The first failure opens a window of {@link Limit#window()}.
 * Reaching {@link Limit#maxFailures()} inside that window refuses the key for a full window counted from the failure
 * that reached the limit. Refused attempts are not counted, and an expired window starts again with the next failure.
 * <p>
 * Counting windows and refusals are kept in two insertion-ordered maps. A window never changes its expiry once it is
 * created, and every window of one limiter lasts the same time, so each map is ordered by expiry. Expired windows sit at
 * the head of their map and are dropped there. When the limiter is full, the victim is the oldest counting window, and
 * only when none is left the oldest refusal. Eviction never scans the whole map.
 */
@ApplicationScoped
public class FailureWindowLimiter {

    static final int MAX_TRACKED_KEYS = 4096;

    private final Clock clock;
    private final Map<Key, Window> counting;
    private final Map<Key, Window> refusing;

    public FailureWindowLimiter(Clock clock) {
        this.clock = clock;
        this.counting = new LinkedHashMap<>();
        this.refusing = new LinkedHashMap<>();
    }

    public synchronized boolean isBlocked(Key key, Limit limit) {
        Window window = refusing.get(key);
        return window != null
                && window.expiresAt().isAfter(clock.instant())
                && window.failures() >= limit.maxFailures();
    }

    public synchronized int recordFailure(Key key, Limit limit) {
        Instant now = clock.instant();
        dropExpired(now);
        Window refused = refusing.get(key);
        if (refused != null) {
            return refused.failures();
        }
        Window current = counting.get(key);
        if (current != null) {
            return countFailure(key, current, limit, now);
        }
        makeRoom();
        Instant expiresAt = now.plus(limit.window());
        if (limit.maxFailures() <= 1) {
            refusing.put(key, new Window(1, expiresAt));
        } else {
            counting.put(key, new Window(1, expiresAt));
        }
        return 1;
    }

    public synchronized void reset(Key key) {
        counting.remove(key);
        refusing.remove(key);
    }

    synchronized int trackedCount() {
        return counting.size() + refusing.size();
    }

    private int countFailure(Key key, Window current, Limit limit, Instant now) {
        int failures = current.failures() + 1;
        if (failures >= limit.maxFailures()) {
            counting.remove(key);
            refusing.put(key, new Window(failures, now.plus(limit.window())));
        } else {
            counting.put(key, new Window(failures, current.expiresAt()));
        }
        return failures;
    }

    private void dropExpired(Instant now) {
        dropExpiredFrom(counting, now);
        dropExpiredFrom(refusing, now);
    }

    private static void dropExpiredFrom(Map<Key, Window> windows, Instant now) {
        Iterator<Window> values = windows.values().iterator();
        while (values.hasNext() && !values.next().expiresAt().isAfter(now)) {
            values.remove();
        }
    }

    private void makeRoom() {
        if (trackedCount() < MAX_TRACKED_KEYS) {
            return;
        }
        Map<Key, Window> victims = counting.isEmpty() ? refusing : counting;
        Iterator<Key> oldest = victims.keySet().iterator();
        oldest.next();
        oldest.remove();
    }

    public record Key(String scope, String subject, String clientAddress) {

        public Key {
            scope = scope == null ? "" : scope;
            subject = subject == null ? "" : subject;
            clientAddress = clientAddress == null ? "" : clientAddress;
        }
    }

    public record Limit(int maxFailures, Duration window) {

        public Limit {
            maxFailures = Math.max(1, maxFailures);
            Objects.requireNonNull(window, "window");
        }
    }

    private record Window(int failures, Instant expiresAt) {
    }
}
