package dev.omatheusmesmo.ahem.application.port;

import java.util.Optional;

import dev.omatheusmesmo.ahem.domain.OAuthClient;

public interface OAuthClientRepository {

    OAuthClient save(OAuthClient client);

    Optional<OAuthClient> findById(String id);
}
