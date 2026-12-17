package io.github.omatheusmesmo.ahem.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record SocialAccount(
        UUID id,
        Network network,
        String externalId,
        String handle,
        String displayName,
        AccountStatus status,
        Instant createdAt,
        Instant updatedAt) {

    public SocialAccount {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(network, "network");
        Objects.requireNonNull(externalId, "externalId");
        Objects.requireNonNull(handle, "handle");
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(createdAt, "createdAt");
        Objects.requireNonNull(updatedAt, "updatedAt");
    }
}
