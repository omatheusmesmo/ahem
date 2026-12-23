package dev.omatheusmesmo.ahem.application.oauth;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import jakarta.enterprise.context.ApplicationScoped;

import dev.omatheusmesmo.ahem.application.publishing.SchedulerConfig;

/**
 * Remembers the accounts whose last token refresh failed for a passing reason. The delay doubles
 * from {@code ahem.scheduler.base-backoff} up to {@code ahem.scheduler.max-backoff}, or follows what
 * the network asked for when that is longer. After {@code ahem.scheduler.max-attempts} failures in a
 * row the account health reports it. There is one entry per connected account at most, kept in
 * memory: a restart starts counting again.
 */
@ApplicationScoped
public class RefreshBackoff {

    private final Map<UUID, Failures> failures = new ConcurrentHashMap<>();
    private final SchedulerConfig config;
    private final Clock clock;

    public RefreshBackoff(SchedulerConfig config, Clock clock) {
        this.config = config;
        this.clock = clock;
    }

    /**
     * @return the time left before the account may be refreshed again, or null when it may be now
     */
    public Duration remaining(UUID accountId) {
        Failures current = failures.get(accountId);
        if (current == null) {
            return null;
        }
        Duration left = Duration.between(clock.instant(), current.notBefore());
        return left.isPositive() ? left : null;
    }

    public Duration failed(UUID accountId, Duration asked) {
        Instant now = clock.instant();
        Failures updated = failures.compute(accountId, (id, previous) -> {
            int count = previous == null ? 1 : previous.count() + 1;
            return new Failures(count, now.plus(delay(count, asked)));
        });
        return Duration.between(now, updated.notBefore());
    }

    public boolean isFailing(UUID accountId) {
        Failures current = failures.get(accountId);
        return current != null && current.count() >= config.maxAttempts();
    }

    public void clear(UUID accountId) {
        failures.remove(accountId);
    }

    private Duration delay(int count, Duration asked) {
        Duration exponential = config.baseBackoff().multipliedBy(1L << Math.min(count - 1, 20));
        Duration capped = exponential.compareTo(config.maxBackoff()) > 0 ? config.maxBackoff() : exponential;
        return asked != null && asked.compareTo(capped) > 0 ? asked : capped;
    }

    private record Failures(int count, Instant notBefore) {
    }
}
