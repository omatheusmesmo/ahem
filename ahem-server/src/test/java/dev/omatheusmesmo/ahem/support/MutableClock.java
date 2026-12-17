package dev.omatheusmesmo.ahem.support;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicReference;

import jakarta.annotation.Priority;
import jakarta.inject.Singleton;

/**
 * Test {@link Clock} overriding {@link dev.omatheusmesmo.ahem.application.ClockProducer}. Behaves
 * as UTC system time unless {@link #fix(Instant)} is called.
 */
@Singleton
@Priority(1)
public class MutableClock extends Clock {

    private final AtomicReference<Instant> fixed = new AtomicReference<>();
    private final ZoneId zone;

    public MutableClock() {
        this(ZoneOffset.UTC);
    }

    private MutableClock(ZoneId zone) {
        this.zone = zone;
    }

    public void fix(Instant instant) {
        fixed.set(instant);
    }

    public void advance(Duration duration) {
        fixed.updateAndGet(current -> (current != null ? current : Instant.now()).plus(duration));
    }

    public void reset() {
        fixed.set(null);
    }

    @Override
    public ZoneId getZone() {
        return zone;
    }

    @Override
    public Clock withZone(ZoneId newZone) {
        MutableClock view = new MutableClock(newZone);
        view.fixed.set(fixed.get());
        return view;
    }

    @Override
    public Instant instant() {
        Instant current = fixed.get();
        return current != null ? current : Instant.now();
    }
}
