package dev.omatheusmesmo.ahem.api;

import java.time.Instant;
import java.util.UUID;

public record ManualTaskResponse(
        UUID id,
        UUID publicationId,
        String kind,
        String title,
        String instructions,
        String link,
        String status,
        Instant createdAt,
        Instant completedAt) {
}
