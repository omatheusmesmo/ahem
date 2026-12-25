package dev.omatheusmesmo.ahem.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * A device authorization of RFC 8628. Only the SHA-256 hashes of the two codes are stored. The owner and the role
 * are set when a person decides.
 */
public record DeviceAuthorization(
        UUID id,
        String deviceCodeHash,
        String userCodeHash,
        String clientId,
        String scope,
        String resource,
        DeviceAuthorizationStatus status,
        UUID ownerUserId,
        Role role,
        Instant createdAt,
        Instant expiresAt,
        int intervalSeconds,
        Instant lastPolledAt) {

    public DeviceAuthorization {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(deviceCodeHash, "deviceCodeHash");
        Objects.requireNonNull(userCodeHash, "userCodeHash");
        Objects.requireNonNull(clientId, "clientId");
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(createdAt, "createdAt");
        Objects.requireNonNull(expiresAt, "expiresAt");
    }

    public boolean isExpired(Instant now) {
        return !expiresAt.isAfter(now);
    }

    public boolean isAwaitingDecision(Instant now) {
        return status == DeviceAuthorizationStatus.PENDING && !isExpired(now);
    }

    /** Whether a poll at this moment comes before the interval since the previous one has passed. */
    public boolean isPolledTooSoon(Instant now) {
        return lastPolledAt != null && now.isBefore(lastPolledAt.plusSeconds(intervalSeconds));
    }
}
