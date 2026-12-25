package dev.omatheusmesmo.ahem.application.port;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.domain.AccountStatus;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.SocialAccount;

public interface SocialAccountRepository {

    SocialAccount save(SocialAccount account);

    Optional<SocialAccount> findById(UUID ownerId, UUID id);

    Optional<SocialAccount> findByNetworkAndExternalId(UUID ownerId, Network network, String externalId);

    List<SocialAccount> list(UUID ownerId, PageRequest page);

    List<SocialAccount> listByStatus(UUID ownerId, AccountStatus status, PageRequest page);

    List<SocialAccount> listActiveByNetwork(UUID ownerId, Network network);

    boolean deleteById(UUID ownerId, UUID id);

    /** For work that starts from a stored account id, such as token refresh after a network call. */
    Optional<SocialAccount> findByIdAcrossOwners(UUID id);

    /**
     * Reads the account and locks its row until the current transaction ends. For token refresh, which starts
     * from a stored account id.
     */
    Optional<SocialAccount> findByIdForUpdateAcrossOwners(UUID id);

    /** For background jobs. */
    List<SocialAccount> listAcrossOwners(PageRequest page);

    /** Whether another user connected the same account of the network through the app of the instance. */
    boolean isSharedThroughInstanceAppAcrossOwners(UUID ownerId, Network network, String externalId);

    /**
     * Locks the account for the rest of the transaction, so that nothing is stored for it while it is disconnected.
     *
     * @return false when the account is disconnected or does not exist
     */
    boolean lockConnected(UUID id);

    /**
     * Records that the long post permission of the account is being asked for now.
     *
     * @return false when it was already asked for less than {@code interval} ago, or the account is disconnected
     */
    boolean claimLongPostsCheckAcrossOwners(UUID id, Instant now, Duration interval);

    /** The expiry that a warning was last sent for. */
    Optional<Instant> expiryWarnedForAcrossOwners(UUID id);

    void markExpiryWarnedAcrossOwners(UUID id, Instant expiresAt);
}
