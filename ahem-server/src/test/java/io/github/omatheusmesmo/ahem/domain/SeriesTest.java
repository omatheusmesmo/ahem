package io.github.omatheusmesmo.ahem.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.UUID;

import org.junit.jupiter.api.Test;

class SeriesTest {

    @Test
    void slotIsConvertedWithTheOffsetOfTheSeriesTimeZone() {
        Series series = seriesIn(Series.DEFAULT_TIMEZONE);

        assertEquals(Instant.parse("2026-07-01T12:00:00Z"), series.instantAt(LocalDateTime.of(2026, 7, 1, 9, 0)));
    }

    @Test
    void slotInADaylightSavingGapMovesForward() {
        Series series = seriesIn("America/New_York");

        assertEquals(Instant.parse("2026-03-08T07:30:00Z"), series.instantAt(LocalDateTime.of(2026, 3, 8, 2, 30)));
    }

    @Test
    void ambiguousSlotTakesTheEarlierOffset() {
        Series series = seriesIn("America/New_York");

        assertEquals(Instant.parse("2026-11-01T05:30:00Z"), series.instantAt(LocalDateTime.of(2026, 11, 1, 1, 30)));
    }

    private static Series seriesIn(String zone) {
        return new Series(UUID.randomUUID(), "series", "Series", ZoneId.of(zone));
    }
}
