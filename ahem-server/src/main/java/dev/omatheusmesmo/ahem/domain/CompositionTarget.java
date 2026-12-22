package dev.omatheusmesmo.ahem.domain;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * One account that should receive a composition, with what differs from the base content for it.
 * {@code null} overrides keep the base; an empty {@code media} override means no media. A list of
 * {@code items} replaces text, title and media altogether.
 */
public record CompositionTarget(UUID accountId, PublicationFormat format, Instant scheduledAt, boolean singlePost,
        Boolean madeForKids, String title, String text, List<UUID> media, List<PublicationItem> items) {

    public CompositionTarget {
        Objects.requireNonNull(accountId, "accountId");
        scheduledAt = scheduledAt == null ? null : scheduledAt.truncatedTo(ChronoUnit.MICROS);
        media = media == null ? null : List.copyOf(media);
        items = items == null || items.isEmpty() ? null : List.copyOf(items);
        if (items != null && (title != null || text != null || media != null)) {
            throw new DomainException("Override either the items, or the title, text and media, not both");
        }
        if (items != null && items.stream().map(PublicationItem::position).distinct().count() != items.size()) {
            throw new DomainException("Two items of a target share a position");
        }
    }
}
