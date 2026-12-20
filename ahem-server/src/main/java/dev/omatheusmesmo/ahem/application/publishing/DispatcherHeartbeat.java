package dev.omatheusmesmo.ahem.application.publishing;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;

import io.quarkus.runtime.StartupEvent;
import io.quarkus.scheduler.Scheduler;

/**
 * Tracks the last successful scheduler poll so liveness checks can detect a stalled dispatcher.
 */
@ApplicationScoped
public class DispatcherHeartbeat {

    private static final long MAX_MISSED_INTERVALS = 3L;

    private final SchedulerConfig schedulerConfig;
    private final Scheduler scheduler;
    private final Clock clock;
    private final AtomicReference<Instant> lastSuccessfulPollAt = new AtomicReference<>();

    public DispatcherHeartbeat(SchedulerConfig schedulerConfig, Scheduler scheduler, Clock clock) {
        this.schedulerConfig = schedulerConfig;
        this.scheduler = scheduler;
        this.clock = clock;
    }

    void onStart(@Observes StartupEvent started) {
        recordPoll();
    }

    public void recordPoll() {
        lastSuccessfulPollAt.set(clock.instant());
    }

    public void setLastSuccessfulPollAt(Instant instant) {
        lastSuccessfulPollAt.set(instant);
    }

    public Instant lastSuccessfulPollAt() {
        return lastSuccessfulPollAt.get();
    }

    public boolean schedulerRunning() {
        return scheduler.isRunning();
    }

    public Duration maxAllowedAge() {
        return schedulerConfig.pollInterval().multipliedBy(MAX_MISSED_INTERVALS);
    }

    public Snapshot snapshot() {
        boolean running = schedulerRunning();
        Instant last = lastSuccessfulPollAt.get();
        Duration maxAge = maxAllowedAge();
        if (!running) {
            return new Snapshot(false, last, Duration.ZERO, maxAge, true);
        }
        if (last == null) {
            return new Snapshot(true, null, maxAge, maxAge, false);
        }
        Duration age = Duration.between(last, clock.instant());
        if (age.isNegative()) {
            age = Duration.ZERO;
        }
        boolean healthy = age.compareTo(maxAge) <= 0;
        return new Snapshot(true, last, age, maxAge, healthy);
    }

    public record Snapshot(
            boolean schedulerRunning,
            Instant lastPollAt,
            Duration age,
            Duration maxAllowedAge,
            boolean healthy) {
    }
}
