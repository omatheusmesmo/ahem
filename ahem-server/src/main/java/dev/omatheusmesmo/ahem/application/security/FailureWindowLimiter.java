package dev.omatheusmesmo.ahem.application.security;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

import jakarta.enterprise.context.ApplicationScoped;

/**
 * Bounded in-memory count of failed attempts per key. The first failure opens a window of {@link Limit#window()}.
 * Reaching {@link Limit#maxFailures()} inside that window refuses the key for a full window counted from the failure
 * that reached the limit. Refused attempts are not counted, and an expired window starts again with the next failure.
 */
@ApplicationScoped
public class FailureWindowLimiter {

    static final int MAX_TRACKED_KEYS = 4096;

    private final Clock clock;
    private final Map<Key, Window> windows;

    public FailureWindowLimiter(Clock clock) {
        this.clock = clock;
        this.windows = new LinkedHashMap<>();
    }

    public synchronized boolean isBlocked(Key key, Limit limit) {
        Window window = windows.get(key);
        return window != null && window.blocked() && window.expiresAt().isAfter(clock.instant());
    }

    public synchronized int recordFailure(Key key, Limit limit) {
        Instant now = clock.instant();
        Window current = windows.get(key);
        if (current != null && current.expiresAt().isAfter(now)) {
            if (current.blocked()) {
                return current.failures();
            }
            int failures = current.failures() + 1;
            boolean blocked = failures >= limit.maxFailures();
            windows.put(key, new Window(failures, blocked ? now.plus(limit.window()) : current.expiresAt(), blocked));
            return failures;
        }
        if (current == null && windows.size() >= MAX_TRACKED_KEYS) {
            makeRoom(now);
        }
        boolean blocked = limit.maxFailures() <= 1;
        windows.put(key, new Window(1, now.plus(limit.window()), blocked));
        return 1;
    }

    public synchronized void reset(Key key) {
        windows.remove(key);
    }

    synchronized int trackedCount() {
        return windows.size();
    }

    private void makeRoom(Instant now) {
        windows.entrySet().removeIf(entry -> !entry.getValue().expiresAt().isAfter(now));
        if (windows.size() < MAX_TRACKED_KEYS) {
            return;
        }
        Key victim = windows.entrySet().stream()
                .filter(entry -> !entry.getValue().blocked())
                .map(Map.Entry::getKey)
                .findFirst()
                .orElseGet(() -> windows.keySet().iterator().next());
        windows.remove(victim);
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

    private record Window(int failures, Instant expiresAt, boolean blocked) {
    }
}
