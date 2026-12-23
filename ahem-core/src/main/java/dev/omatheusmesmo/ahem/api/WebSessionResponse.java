package dev.omatheusmesmo.ahem.api;

import java.time.Instant;
import java.util.UUID;

/**
 * A web session that is still active. {@code id} names it for a revocation and cannot be used to sign in.
 */
public record WebSessionResponse(
        UUID id,
        UUID userId,
        String username,
        Instant createdAt,
        Instant lastSeenAt,
        String signInAddress,
        String lastSeenAddress,
        String userAgent) {
}
