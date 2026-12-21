package dev.omatheusmesmo.ahem.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * A hashed access or refresh token belonging to an {@link OAuthGrant}.
 */
public record OAuthToken(
        UUID id,
        UUID grantId,
        String tokenHash,
        OAuthTokenKind kind,
        int generation,
        Instant createdAt,
        Instant expiresAt,
        Instant rotatedAt,
        Instant revokedAt) {

    public OAuthToken {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(grantId, "grantId");
        Objects.requireNonNull(tokenHash, "tokenHash");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(createdAt, "createdAt");
        Objects.requireNonNull(expiresAt, "expiresAt");
    }

    public boolean isRotated() {
        return rotatedAt != null;
    }

    public boolean isRevoked() {
        return revokedAt != null;
    }

    public boolean isExpired(Instant now) {
        return !expiresAt.isAfter(now);
    }

    public boolean isActive(Instant now) {
        return !isRevoked() && !isRotated() && !isExpired(now);
    }
}
