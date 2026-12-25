package dev.omatheusmesmo.ahem.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;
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

    @Test
    void aShiftKeepsTheWallClockTimeAcrossADaylightSavingChange() {
        Series series = seriesIn("America/New_York");
        Instant before = series.instantAt(LocalDateTime.of(2026, 3, 7, 9, 0));

        assertEquals(series.instantAt(LocalDateTime.of(2026, 3, 9, 9, 0)), series.shifted(before, 2));
    }

    @Test
    void aShiftDoesNotCountQuietWeekdaysInEitherDirection() {
        Series series = seriesIn("America/Sao_Paulo")
                .withQuietWeekdays(Set.of(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY));
        Instant friday = series.instantAt(LocalDateTime.of(2027, 1, 8, 22, 30));
        Instant monday = series.instantAt(LocalDateTime.of(2027, 1, 11, 22, 30));

        assertEquals(monday, series.shifted(friday, 1));
        assertEquals(friday, series.shifted(monday, -1));
        assertEquals(series.instantAt(LocalDateTime.of(2027, 1, 18, 22, 30)), series.shifted(friday, 6));
    }

    @Test
    void aShiftNeedsDaysAndAWeekdayToMoveTo() {
        Series open = seriesIn("UTC");
        Series closed = open.withQuietWeekdays(Set.of(DayOfWeek.values()));
        Instant slot = Instant.parse("2027-01-08T12:00:00Z");

        assertThrows(DomainException.class, () -> open.shifted(slot, 0));
        assertThrows(DomainException.class, () -> closed.shifted(slot, 1));
    }
}
