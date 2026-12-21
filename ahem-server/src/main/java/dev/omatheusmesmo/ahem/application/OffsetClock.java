package dev.omatheusmesmo.ahem.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

import jakarta.annotation.Priority;
import jakarta.enterprise.inject.Alternative;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import io.quarkus.arc.properties.IfBuildProperty;

/**
 * Build-time gated {@link Clock} that adds a mutable offset to the system UTC clock for
 * end-to-end tests. Compiled out of production builds unless
 * {@code ahem.test.clock-control.enabled=true} is set at build time.
 */
@Singleton
@Alternative
@Priority(10)
@IfBuildProperty(name = "ahem.test.clock-control.enabled", stringValue = "true")
public class OffsetClock extends Clock {

    private final Clock base;
    private final AtomicReference<Duration> offset;

    @Inject
    public OffsetClock() {
        this(Clock.systemUTC(), new AtomicReference<>(Duration.ZERO));
    }

    private OffsetClock(Clock base, AtomicReference<Duration> offset) {
        this.base = Objects.requireNonNull(base, "base");
        this.offset = Objects.requireNonNull(offset, "offset");
    }

    static OffsetClock withBase(Clock base) {
        return new OffsetClock(base, new AtomicReference<>(Duration.ZERO));
    }

    public Duration advance(Duration delta) {
        Objects.requireNonNull(delta, "delta");
        return offset.updateAndGet(current -> current.plus(delta));
    }

    public void reset() {
        offset.set(Duration.ZERO);
    }

    public Duration offset() {
        return offset.get();
    }

    @Override
    public ZoneId getZone() {
        return base.getZone();
    }

    @Override
    public Clock withZone(ZoneId newZone) {
        return new OffsetClock(base.withZone(newZone), offset);
    }

    @Override
    public Instant instant() {
        return base.instant().plus(offset.get());
    }

    public static OffsetClock systemUtc() {
        return withBase(Clock.system(ZoneOffset.UTC));
    }
}
