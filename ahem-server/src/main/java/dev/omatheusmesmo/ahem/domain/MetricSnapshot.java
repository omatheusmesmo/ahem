package dev.omatheusmesmo.ahem.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record MetricSnapshot(
        UUID id,
        UUID publicationId,
        Instant capturedAt,
        Integer hoursAfterPublish,
        MetricValues values,
        MetricSource source,
        String note) {

    public MetricSnapshot {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(publicationId, "publicationId");
        Objects.requireNonNull(capturedAt, "capturedAt");
        Objects.requireNonNull(values, "values");
        Objects.requireNonNull(source, "source");
        if (hoursAfterPublish != null && hoursAfterPublish < 0) {
            throw new DomainException("hoursAfterPublish must not be negative");
        }
    }
}
