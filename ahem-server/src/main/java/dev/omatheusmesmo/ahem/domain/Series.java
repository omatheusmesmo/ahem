package dev.omatheusmesmo.ahem.domain;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

public record Series(UUID id, UUID ownerId, String slug, String title, ZoneId timezone,
        Set<DayOfWeek> quietWeekdays) {

    public static final String DEFAULT_TIMEZONE = "America/Sao_Paulo";

    public Series {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(ownerId, "ownerId");
        Objects.requireNonNull(slug, "slug");
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(timezone, "timezone");
        quietWeekdays = inWeekOrder(quietWeekdays);
    }

    public Series(UUID id, UUID ownerId, String slug, String title, ZoneId timezone) {
        this(id, ownerId, slug, title, timezone, Set.of());
    }

    /**
     * The weekdays with these English names, as {@link DayOfWeek} spells them.
     */
    public static Set<DayOfWeek> weekdays(Collection<String> names) {
        Set<DayOfWeek> days = EnumSet.noneOf(DayOfWeek.class);
        for (String name : names) {
            try {
                days.add(DayOfWeek.valueOf(name));
            } catch (IllegalArgumentException unknown) {
                throw new DomainException("A weekday is one of MONDAY to SUNDAY, in capitals");
            }
        }
        return days;
    }

    public Series withQuietWeekdays(Set<DayOfWeek> days) {
        return new Series(id, ownerId, slug, title, timezone, days);
    }

    private static Set<DayOfWeek> inWeekOrder(Set<DayOfWeek> days) {
        Set<DayOfWeek> ordered = EnumSet.noneOf(DayOfWeek.class);
        ordered.addAll(Objects.requireNonNull(days, "quietWeekdays"));
        return Collections.unmodifiableSet(ordered);
    }

    /**
     * The instant of a wall clock slot in the time zone of this series. A slot that falls in a daylight
     * saving gap moves forward by the length of the gap, and an ambiguous slot takes the earlier offset.
     */
    public Instant instantAt(LocalDateTime slot) {
        return slot.atZone(timezone).toInstant();
    }

    /** A publication only ever uses what belongs to its own owner. */
    public void requireOwnedBy(UUID userId) {
        if (!ownerId.equals(userId)) {
            throw new DomainException("A publication cannot use a series of another user");
        }
    }
}
