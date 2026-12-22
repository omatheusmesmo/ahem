package dev.omatheusmesmo.ahem.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * An approved OAuth 2.1 grant representing a refresh token family and its granted role.
 */
public record OAuthGrant(
        UUID id,
        UUID ownerUserId,
        String clientId,
        String clientName,
        Role role,
        String resource,
        Instant createdAt,
        Instant lastUsedAt,
        Instant revokedAt,
        String revocationReason) {

    public OAuthGrant {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(ownerUserId, "ownerUserId");
        Objects.requireNonNull(clientId, "clientId");
        Objects.requireNonNull(clientName, "clientName");
        Objects.requireNonNull(role, "role");
        Objects.requireNonNull(createdAt, "createdAt");
    }

    public boolean isRevoked() {
        return revokedAt != null;
    }

    public OAuthGrant revoked(Instant now, String reason) {
        return isRevoked() ? this
                : new OAuthGrant(id, ownerUserId, clientId, clientName, role, resource, createdAt, lastUsedAt, now,
                        reason);
    }

    public Set<Role> grantedRoles() {
        return role.implied();
    }
}
