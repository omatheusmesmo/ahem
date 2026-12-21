package dev.omatheusmesmo.ahem.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;

class OffsetClockTest {

    private static final Instant BASE = Instant.parse("2026-06-01T10:00:00Z");

    @Test
    void advancesCumulativelyAndResets() {
        OffsetClock clock = OffsetClock.withBase(Clock.fixed(BASE, ZoneOffset.UTC));

        assertEquals(BASE, clock.instant());
        assertEquals(Duration.ZERO, clock.offset());

        assertEquals(Duration.ofHours(2), clock.advance(Duration.ofHours(2)));
        assertEquals(BASE.plus(Duration.ofHours(2)), clock.instant());

        assertEquals(Duration.ofHours(2).plusMinutes(15), clock.advance(Duration.ofMinutes(15)));
        assertEquals(BASE.plus(Duration.ofHours(2)).plus(Duration.ofMinutes(15)), clock.instant());

        clock.reset();
        assertEquals(Duration.ZERO, clock.offset());
        assertEquals(BASE, clock.instant());
    }

    @Test
    void withZoneSharesOffset() {
        OffsetClock clock = OffsetClock.withBase(Clock.fixed(BASE, ZoneOffset.UTC));
        Clock zoned = clock.withZone(ZoneId.of("America/Sao_Paulo"));

        clock.advance(Duration.ofDays(1));
        assertEquals(BASE.plus(Duration.ofDays(1)), zoned.instant());
        assertEquals(ZoneId.of("America/Sao_Paulo"), zoned.getZone());
    }

    @Test
    void rejectsNullDelta() {
        OffsetClock clock = OffsetClock.withBase(Clock.fixed(BASE, ZoneOffset.UTC));
        assertThrows(NullPointerException.class, () -> clock.advance(null));
    }
}
