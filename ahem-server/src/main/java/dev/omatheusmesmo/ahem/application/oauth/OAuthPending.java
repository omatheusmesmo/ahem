package dev.omatheusmesmo.ahem.application.oauth;

import java.net.URI;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import dev.omatheusmesmo.ahem.domain.Network;

/**
 * In-flight OAuth authorization state kept until the callback arrives or expires. It belongs to the user who
 * started the flow; {@code webSession} says that this user did so in the web UI.
 */
public record OAuthPending(
        String state,
        UUID ownerId,
        boolean webSession,
        Network network,
        String pkceVerifier,
        URI redirectUri,
        Instant createdAt,
        Instant expiresAt) {

    public OAuthPending {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(ownerId, "ownerId");
        Objects.requireNonNull(network, "network");
        Objects.requireNonNull(pkceVerifier, "pkceVerifier");
        Objects.requireNonNull(redirectUri, "redirectUri");
        Objects.requireNonNull(createdAt, "createdAt");
        Objects.requireNonNull(expiresAt, "expiresAt");
    }
}
