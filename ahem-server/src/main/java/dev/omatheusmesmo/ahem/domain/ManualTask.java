package dev.omatheusmesmo.ahem.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record ManualTask(
        UUID id,
        UUID publicationId,
        String kind,
        String title,
        String instructions,
        String link,
        ManualTaskStatus status,
        Instant createdAt,
        Instant completedAt) {

    public ManualTask {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(publicationId, "publicationId");
        if (kind == null || kind.isBlank()) {
            throw new IllegalArgumentException("kind cannot be blank");
        }
        if (title == null || title.isBlank()) {
            throw new IllegalArgumentException("title cannot be blank");
        }
        Objects.requireNonNull(instructions, "instructions");
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(createdAt, "createdAt");
    }

    public ManualTask complete(Instant now) {
        Objects.requireNonNull(now, "now");
        if (status == ManualTaskStatus.DONE) {
            return this;
        }
        if (status == ManualTaskStatus.DISMISSED) {
            throw new DomainException("Manual task " + id + " is already dismissed");
        }
        return new ManualTask(id, publicationId, kind, title, instructions, link, ManualTaskStatus.DONE, createdAt,
                now);
    }

    public ManualTask dismiss(Instant now) {
        Objects.requireNonNull(now, "now");
        if (status == ManualTaskStatus.DISMISSED) {
            return this;
        }
        if (status == ManualTaskStatus.DONE) {
            throw new DomainException("Manual task " + id + " is already done");
        }
        return new ManualTask(id, publicationId, kind, title, instructions, link, ManualTaskStatus.DISMISSED,
                createdAt, now);
    }
}
