package dev.omatheusmesmo.ahem.application.security.oauth;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

import jakarta.enterprise.context.ApplicationScoped;

/**
 * Bounded in-memory rate limiter for dynamic client registration.
 */
@ApplicationScoped
public class RegistrationRateLimiter {

    private static final int MAX_TRACKED_KEYS = 1024;
    private static final Duration WINDOW = Duration.ofMinutes(1);

    private final Clock clock;
    private final OAuthServerConfig config;
    private final Map<String, WindowState> buckets;

    public RegistrationRateLimiter(Clock clock, OAuthServerConfig config) {
        this.clock = clock;
        this.config = config;
        this.buckets = new LinkedHashMap<>();
    }

    public synchronized boolean tryAcquire(String key) {
        String effectiveKey = key == null || key.isBlank() ? "unknown" : key;
        Instant now = clock.instant();
        pruneExpired(now);
        WindowState state = buckets.get(effectiveKey);
        if (state == null || !state.windowEnd.isAfter(now)) {
            if (buckets.size() >= MAX_TRACKED_KEYS) {
                evictOldest();
            }
            buckets.put(effectiveKey, new WindowState(now.plus(WINDOW), 1));
            return true;
        }
        int limit = Math.max(1, config.registrationRateLimitPerMinute());
        if (state.count >= limit) {
            return false;
        }
        buckets.put(effectiveKey, new WindowState(state.windowEnd, state.count + 1));
        return true;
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
