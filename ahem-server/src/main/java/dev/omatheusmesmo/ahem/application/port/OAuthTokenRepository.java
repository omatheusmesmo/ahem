package dev.omatheusmesmo.ahem.application.port;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import dev.omatheusmesmo.ahem.domain.OAuthToken;

public interface OAuthTokenRepository {

    OAuthToken save(OAuthToken token);

    Optional<OAuthToken> findByTokenHash(String tokenHash);

    boolean markRotated(UUID id, Instant rotatedAt);

    void revokeAllForGrant(UUID grantId, Instant revokedAt);

    void revokeAll(Instant revokedAt);
}
