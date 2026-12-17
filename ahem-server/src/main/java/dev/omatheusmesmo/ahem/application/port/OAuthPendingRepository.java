package dev.omatheusmesmo.ahem.application.port;

import java.time.Instant;
import java.util.Optional;

import dev.omatheusmesmo.ahem.application.oauth.OAuthPending;

public interface OAuthPendingRepository {

    void save(OAuthPending pending);

    /**
     * Atomically retrieves and removes the pending authorization for {@code state}, ensuring each
     * state token can only be consumed once.
     */
    Optional<OAuthPending> consume(String state);

    int deleteExpired(Instant cutoff);
}
