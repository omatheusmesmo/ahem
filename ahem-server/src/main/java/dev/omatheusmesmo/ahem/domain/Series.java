package dev.omatheusmesmo.ahem.domain;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Objects;
import java.util.UUID;

public record Series(UUID id, UUID ownerId, String slug, String title, ZoneId timezone) {

    public static final String DEFAULT_TIMEZONE = "America/Sao_Paulo";

    public Series {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(ownerId, "ownerId");
        Objects.requireNonNull(slug, "slug");
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(timezone, "timezone");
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
