package dev.omatheusmesmo.ahem.application.security;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

import jakarta.enterprise.context.ApplicationScoped;

/**
 * Bounded in-memory per-client-address rate limiter for authentication and OAuth callback endpoints.
 */
@ApplicationScoped
public class ClientRateLimiter {

    static final int MAX_TRACKED_KEYS = 2048;
    private static final Duration WINDOW = Duration.ofMinutes(1);

    private final Clock clock;
    private final Map<String, WindowState> buckets;

    public ClientRateLimiter(Clock clock) {
        this.clock = clock;
        this.buckets = new LinkedHashMap<>();
    }

    public synchronized boolean tryAcquire(String bucket, String clientAddress, int limitPerMinute) {
        String key = (bucket == null ? "default" : bucket) + ":"
                + (clientAddress == null || clientAddress.isBlank() ? "unknown" : clientAddress);
        Instant now = clock.instant();
        pruneExpired(now);
        WindowState state = buckets.get(key);
        if (state == null || !state.windowEnd.isAfter(now)) {
            if (buckets.size() >= MAX_TRACKED_KEYS) {
                evictOldest();
            }
            buckets.put(key, new WindowState(now.plus(WINDOW), 1));
            return true;
        }
        int limit = Math.max(1, limitPerMinute);
        if (state.count >= limit) {
            return false;
        }
        buckets.put(key, new WindowState(state.windowEnd, state.count + 1));
        return true;
    }

    synchronized int trackedCount() {
        return buckets.size();
    }

    private void pruneExpired(Instant now) {
        Iterator<Map.Entry<String, WindowState>> iterator = buckets.entrySet().iterator();
        while (iterator.hasNext()) {
            if (!iterator.next().getValue().windowEnd.isAfter(now)) {
                iterator.remove();
            }
        }
    }

    private void evictOldest() {
        Iterator<String> iterator = buckets.keySet().iterator();
        if (iterator.hasNext()) {
            iterator.next();
            iterator.remove();
        }
    }

    private record WindowState(Instant windowEnd, int count) {
    }
}
