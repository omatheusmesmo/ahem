package dev.omatheusmesmo.ahem.application.port;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.domain.AccountStatus;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.SocialAccount;

public interface SocialAccountRepository {

    SocialAccount save(SocialAccount account);

    Optional<SocialAccount> findById(UUID id);

    /**
     * Reads the account and locks its row until the current transaction ends.
     */
    Optional<SocialAccount> findByIdForUpdate(UUID id);

    Optional<SocialAccount> findByNetworkAndExternalId(Network network, String externalId);

    List<SocialAccount> list(PageRequest page);

    List<SocialAccount> listByStatus(AccountStatus status, PageRequest page);

    List<SocialAccount> listActiveByNetwork(Network network);

    boolean deleteById(UUID id);
}
