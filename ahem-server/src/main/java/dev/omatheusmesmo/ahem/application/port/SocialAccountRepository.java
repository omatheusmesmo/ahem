package dev.omatheusmesmo.ahem.application.port;

import java.util.Optional;
import java.util.UUID;

import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.SocialAccount;

public interface SocialAccountRepository {

    SocialAccount save(SocialAccount account);

    Optional<SocialAccount> findById(UUID id);

    Optional<SocialAccount> findByNetworkAndExternalId(Network network, String externalId);
}
