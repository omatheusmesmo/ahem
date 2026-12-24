package dev.omatheusmesmo.ahem.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * A developer app a user registered at a network. The client secret is kept apart, encrypted, and never leaves the
 * server.
 *
 * @param configurationId the login configuration of the app, for a network that has them, or null
 */
public record NetworkApp(UUID id, UUID ownerId, Network network, String clientId, String configurationId,
        Instant createdAt, Instant updatedAt) {

    public NetworkApp {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(ownerId, "ownerId");
        Objects.requireNonNull(network, "network");
        Objects.requireNonNull(clientId, "clientId");
        Objects.requireNonNull(createdAt, "createdAt");
        Objects.requireNonNull(updatedAt, "updatedAt");
    }
}
