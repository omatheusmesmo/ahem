package dev.omatheusmesmo.ahem.application.port;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.domain.OAuthGrant;

public interface OAuthGrantRepository {

    OAuthGrant save(OAuthGrant grant);

    Optional<OAuthGrant> findById(UUID id);

    List<OAuthGrant> findAll(PageRequest page);

    void recordUse(UUID id, Instant usedAt, Instant unlessUsedAfter);

    boolean revoke(UUID id, Instant revokedAt, String reason);

    void revokeAll(Instant revokedAt, String reason);
}
