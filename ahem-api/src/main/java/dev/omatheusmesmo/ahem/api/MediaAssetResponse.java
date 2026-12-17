package dev.omatheusmesmo.ahem.api;

import java.time.Instant;
import java.util.UUID;

/**
 * Metadata of a stored media asset. Bytes are downloaded separately from
 * {@code GET /api/v1/media/{id}/content}.
 */
public record MediaAssetResponse(
        UUID id,
        String sha256,
        String originalFilename,
        String contentType,
        long sizeBytes,
        Integer width,
        Integer height,
        Long durationMs,
        Instant createdAt) {
}
