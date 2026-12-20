package dev.omatheusmesmo.ahem.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record MediaAsset(
        UUID id,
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
        Integer audioChannels) {

    public MediaAsset(UUID id, String sha256, String originalFilename, String contentType, long sizeBytes,
            Integer width, Integer height, Long durationMs, String storagePath, Instant createdAt) {
        this(id, sha256, originalFilename, contentType, sizeBytes, width, height, durationMs, storagePath, createdAt,
                null, null, null, null, null, null, null);
    }

    public MediaAsset {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(sha256, "sha256");
        Objects.requireNonNull(originalFilename, "originalFilename");
        Objects.requireNonNull(contentType, "contentType");
        Objects.requireNonNull(storagePath, "storagePath");
        Objects.requireNonNull(createdAt, "createdAt");
        if (sizeBytes < 0) {
            throw new IllegalArgumentException("sizeBytes must not be negative");
        }
    }
}
