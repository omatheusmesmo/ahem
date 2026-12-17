package io.github.omatheusmesmo.ahem.domain;

import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

public record Post(UUID id, UUID seriesId, int ordinal, String slug, String title, LocalDate plannedDate) {

    public Post {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(seriesId, "seriesId");
        Objects.requireNonNull(slug, "slug");
        Objects.requireNonNull(title, "title");
        if (ordinal < 1) {
            throw new DomainException("A post ordinal starts at 1, got " + ordinal);
        }
    }
}
