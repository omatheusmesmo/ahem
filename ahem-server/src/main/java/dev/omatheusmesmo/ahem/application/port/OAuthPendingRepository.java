package dev.omatheusmesmo.ahem.application.port;

import java.util.Optional;

import dev.omatheusmesmo.ahem.application.oauth.OAuthPending;

public interface OAuthPendingRepository {

    void save(OAuthPending pending);

    /** Looks at a pending authorization without consuming it. */
    Optional<OAuthPending> find(String state);

    /**
     * Atomically retrieves and removes the pending authorization for {@code state}, ensuring each
     * state token can only be consumed once.
     */
    Optional<OAuthPending> consume(String state);
}
