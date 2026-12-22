package dev.omatheusmesmo.ahem.application.port;

import java.util.Optional;

import dev.omatheusmesmo.ahem.domain.OAuthClient;

public interface OAuthClientRepository {

    OAuthClient save(OAuthClient client);

    Optional<OAuthClient> findById(String id);

    /**
     * Counts the clients that have no grant. Until the current transaction ends, other callers of this
     * method wait, so a limit checked against the result cannot be overshot by concurrent requests.
     */
    long lockAndCountWithoutGrant();
}
