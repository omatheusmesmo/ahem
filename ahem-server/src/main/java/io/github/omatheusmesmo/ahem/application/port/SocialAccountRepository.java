package io.github.omatheusmesmo.ahem.application.port;

import java.util.Optional;
import java.util.UUID;

import io.github.omatheusmesmo.ahem.domain.Network;
import io.github.omatheusmesmo.ahem.domain.SocialAccount;

public interface SocialAccountRepository {

    SocialAccount save(SocialAccount account);

    Optional<SocialAccount> findById(UUID id);

    Optional<SocialAccount> findByNetworkAndExternalId(Network network, String externalId);
}
