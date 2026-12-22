package dev.omatheusmesmo.ahem.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * A single-use OAuth 2.1 authorization code bound to a PKCE S256 challenge. Only the SHA-256 hash
 * of the code is stored.
 */
public record OAuthAuthorizationCode(
        UUID id,
        UUID ownerUserId,
        String codeHash,
        String clientId,
        String redirectUri,
        String codeChallenge,
        String codeChallengeMethod,
        String resource,
        Role role,
        Instant createdAt,
        Instant expiresAt,
        Instant consumedAt) {

    public OAuthAuthorizationCode {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(ownerUserId, "ownerUserId");
        Objects.requireNonNull(codeHash, "codeHash");
        Objects.requireNonNull(clientId, "clientId");
        Objects.requireNonNull(redirectUri, "redirectUri");
        Objects.requireNonNull(codeChallenge, "codeChallenge");
        Objects.requireNonNull(codeChallengeMethod, "codeChallengeMethod");
        Objects.requireNonNull(role, "role");
        Objects.requireNonNull(createdAt, "createdAt");
        Objects.requireNonNull(expiresAt, "expiresAt");
    }

    public boolean isConsumed() {
        return consumedAt != null;
    }

    public boolean isExpired(Instant now) {
        return !expiresAt.isAfter(now);
    }
}
