package dev.omatheusmesmo.ahem.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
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

    @Test
    void anotherUserCannotUseTheSeries() {
        Series series = seriesIn(Series.DEFAULT_TIMEZONE);

        series.requireOwnedBy(series.ownerId());

        assertThrows(DomainException.class, () -> series.requireOwnedBy(UUID.randomUUID()));
    }

    @Test
    void anUnknownWeekdayNameIsRefused() {
        List<String> names = List.of("SUNDAY", "Funday");

        assertThrows(DomainException.class, () -> Series.weekdays(names));
    }

    private static Series seriesIn(String zone) {
        return new Series(UUID.randomUUID(), UUID.randomUUID(), "series", "Series", ZoneId.of(zone));
    }
}
