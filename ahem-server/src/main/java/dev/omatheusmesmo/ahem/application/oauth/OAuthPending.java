package dev.omatheusmesmo.ahem.application.oauth;

import java.net.URI;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import dev.omatheusmesmo.ahem.domain.Network;

/**
 * In-flight OAuth authorization state kept until the callback arrives or expires. It belongs to the user who
 * started the flow.
 */
public record OAuthPending(
        String state,
        UUID ownerId,
        Network network,
        String pkceVerifier,
        URI redirectUri,
        Instant createdAt,
        Instant expiresAt,
        UUID networkAppId) {

    public OAuthPending {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(ownerId, "ownerId");
        Objects.requireNonNull(network, "network");
        Objects.requireNonNull(pkceVerifier, "pkceVerifier");
        Objects.requireNonNull(redirectUri, "redirectUri");
        Objects.requireNonNull(createdAt, "createdAt");
        Objects.requireNonNull(expiresAt, "expiresAt");
    }

    /** A flow that goes through the app of the instance. */
    public OAuthPending(
            String state,
            UUID ownerId,
            Network network,
            String pkceVerifier,
            URI redirectUri,
            Instant createdAt,
            Instant expiresAt) {
        this(state, ownerId, network, pkceVerifier, redirectUri, createdAt, expiresAt, null);
    }
}
