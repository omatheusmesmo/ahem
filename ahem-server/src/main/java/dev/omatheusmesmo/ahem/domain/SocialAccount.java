package dev.omatheusmesmo.ahem.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record SocialAccount(
        UUID id,
        UUID ownerId,
        Network network,
        String externalId,
        String handle,
        String displayName,
        AccountStatus status,
        Instant createdAt,
        Instant updatedAt,
        String grantedScopes,
        UUID networkAppId,
        boolean longPosts) {

    public SocialAccount {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(ownerId, "ownerId");
        Objects.requireNonNull(network, "network");
        Objects.requireNonNull(externalId, "externalId");
        Objects.requireNonNull(handle, "handle");
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(createdAt, "createdAt");
        Objects.requireNonNull(updatedAt, "updatedAt");
    }

    public SocialAccount(
            UUID id,
            UUID ownerId,
            Network network,
            String externalId,
            String handle,
            String displayName,
            AccountStatus status,
            Instant createdAt,
            Instant updatedAt) {
        this(id, ownerId, network, externalId, handle, displayName, status, createdAt, updatedAt, null, null, false);
    }

    public SocialAccount(
            UUID id,
            UUID ownerId,
            Network network,
            String externalId,
            String handle,
            String displayName,
            AccountStatus status,
            Instant createdAt,
            Instant updatedAt,
            String grantedScopes) {
        this(id, ownerId, network, externalId, handle, displayName, status, createdAt, updatedAt, grantedScopes,
                null, false);
    }

    /** The account as connected through the app of the user, or through the instance app when null. */
    public SocialAccount connectedThrough(UUID appId, Instant now) {
        return new SocialAccount(id, ownerId, network, externalId, handle, displayName, status, createdAt, now,
                grantedScopes, appId, longPosts);
    }

    public SocialAccount reconnected(String newHandle, String newDisplayName, Instant now) {
        return new SocialAccount(id, ownerId, network, externalId, newHandle, newDisplayName, AccountStatus.ACTIVE, createdAt,
                now, grantedScopes, networkAppId, longPosts);
    }

    public SocialAccount withStatus(AccountStatus newStatus, Instant now) {
        return new SocialAccount(id, ownerId, network, externalId, handle, displayName, newStatus, createdAt, now,
                grantedScopes, networkAppId, longPosts);
    }

    public SocialAccount withGrantedScopes(String newScopes, Instant now) {
        return new SocialAccount(id, ownerId, network, externalId, handle, displayName, status, createdAt, now, newScopes,
                networkAppId, longPosts);
    }

    /** Whether the network lets this account write posts longer than the usual limit. */
    public SocialAccount withLongPosts(boolean allowed, Instant now) {
        return new SocialAccount(id, ownerId, network, externalId, handle, displayName, status, createdAt, now,
                grantedScopes, networkAppId, allowed);
    }

    public boolean hasScope(String scope) {
        if (grantedScopes == null || grantedScopes.isBlank() || scope == null || scope.isBlank()) {
            return false;
        }
        String[] tokens = grantedScopes.trim().split("[\\s,]+");
        for (String token : tokens) {
            if (scope.equals(token)) {
                return true;
            }
        }
        return false;
    }
}
