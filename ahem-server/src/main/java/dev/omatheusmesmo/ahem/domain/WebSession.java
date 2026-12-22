package dev.omatheusmesmo.ahem.domain;

import java.time.Instant;
import java.util.UUID;

/**
 * The server side of one web sign-in. {@code id} names the session in lists and revocations; the value the
 * cookie carries is kept only as {@code tokenHash}, so neither a listing nor the database yields it.
 *
 * @param stepUpAt when the second factor was last verified, null when there is no verification to rely on
 * @param stepUpAddress the client address of that verification
 */
public record WebSession(
        UUID id,
        String tokenHash,
        UUID userId,
        int sessionVersion,
        Instant createdAt,
        Instant lastSeenAt,
        Instant expiresAt,
        String signInAddress,
        String lastSeenAddress,
        String userAgent,
        Instant stepUpAt,
        String stepUpAddress,
        Instant revokedAt) {

    public boolean isRevoked() {
        return revokedAt != null;
    }

    public WebSession withoutStepUp() {
        return new WebSession(id, tokenHash, userId, sessionVersion, createdAt, lastSeenAt, expiresAt,
                signInAddress, lastSeenAddress, userAgent, null, null, revokedAt);
    }
}
