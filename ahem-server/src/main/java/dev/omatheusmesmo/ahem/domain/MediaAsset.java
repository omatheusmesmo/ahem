package dev.omatheusmesmo.ahem.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record MediaAsset(
        UUID id,
        UUID ownerId,
        String sha256,
        String originalFilename,
        String contentType,
        long sizeBytes,
        Integer width,
        Integer height,
        Long durationMs,
        String storagePath,
        Instant createdAt,
        String videoCodec,
        String audioCodec,
        Double frameRate,
        Double minFrameRate,
        Double maxFrameRate,
        Integer audioSampleRate,
        Integer audioChannels,
        Instant purgedAt) {

    public MediaAsset(UUID id, UUID ownerId, String sha256, String originalFilename, String contentType, long sizeBytes,
            Integer width, Integer height, Long durationMs, String storagePath, Instant createdAt, String videoCodec,
            String audioCodec, Double frameRate, Double minFrameRate, Double maxFrameRate, Integer audioSampleRate,
            Integer audioChannels) {
        this(id, ownerId, sha256, originalFilename, contentType, sizeBytes, width, height, durationMs, storagePath,
                createdAt, videoCodec, audioCodec, frameRate, minFrameRate, maxFrameRate, audioSampleRate,
                audioChannels, null);
    }

    public MediaAsset(UUID id, UUID ownerId, String sha256, String originalFilename, String contentType, long sizeBytes,
            Integer width, Integer height, Long durationMs, String storagePath, Instant createdAt) {
        this(id, ownerId, sha256, originalFilename, contentType, sizeBytes, width, height, durationMs, storagePath, createdAt,
                null, null, null, null, null, null, null, null);
    }

    public MediaAsset {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(ownerId, "ownerId");
        Objects.requireNonNull(sha256, "sha256");
        Objects.requireNonNull(originalFilename, "originalFilename");
        Objects.requireNonNull(contentType, "contentType");
        Objects.requireNonNull(storagePath, "storagePath");
        Objects.requireNonNull(createdAt, "createdAt");
        if (sizeBytes < 0) {
            throw new IllegalArgumentException("sizeBytes must not be negative");
        }
    }

    /** Whether the cleanup removed the file. The row stays, so that history still says what was sent. */
    public boolean purged() {
        return purgedAt != null;
    }

    /** A publication only ever uses what belongs to its own owner. */
    public void requireOwnedBy(UUID userId) {
        if (!ownerId.equals(userId)) {
            throw new DomainException("A publication cannot use a media asset of another user");
        }
    }
}
