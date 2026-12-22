package dev.omatheusmesmo.ahem.application.port;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.domain.OAuthGrant;

public interface OAuthGrantRepository {

    OAuthGrant save(OAuthGrant grant);

    /**
     * Resolves the grant behind a token that was presented and verified, whoever owns it. A request about a
     * grant named by id uses {@link #findByIdAndOwner} instead.
     */
    Optional<OAuthGrant> findByTokenGrantId(UUID id);

    Optional<OAuthGrant> findByIdAndOwner(UUID id, UUID ownerUserId);

    List<OAuthGrant> findByOwner(UUID ownerUserId, PageRequest page);

    void recordUse(UUID id, Instant usedAt, Instant unlessUsedAfter);

    boolean revoke(UUID id, Instant revokedAt, String reason);

    void revokeAll(Instant revokedAt, String reason);

    /**
     * @return how many grants of the user were revoked
     */
    int revokeAllForOwner(UUID ownerUserId, Instant revokedAt, String reason);
}
