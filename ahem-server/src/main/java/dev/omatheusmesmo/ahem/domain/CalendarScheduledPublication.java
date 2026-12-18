package dev.omatheusmesmo.ahem.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record CalendarScheduledPublication(
        UUID id,
        UUID postId,
        PublicationFormat format,
        PublicationStatus status,
        Instant scheduledAt) {

    public CalendarScheduledPublication {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(format, "format");
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(scheduledAt, "scheduledAt");
    }

    public Network network() {
        return format.network();
    }
}
