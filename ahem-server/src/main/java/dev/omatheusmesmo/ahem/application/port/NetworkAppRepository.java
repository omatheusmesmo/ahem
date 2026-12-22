package dev.omatheusmesmo.ahem.application.port;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import dev.omatheusmesmo.ahem.application.vault.SealedValue;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.NetworkApp;

public interface NetworkAppRepository {

    void save(NetworkApp app, SealedValue secret);

    Optional<NetworkApp> findByNetwork(UUID ownerId, Network network);

    Optional<NetworkApp> findById(UUID ownerId, UUID id);

    List<NetworkApp> list(UUID ownerId);

    Optional<SealedValue> findSecret(UUID ownerId, UUID id);

    /**
     * Stores the same secret sealed again, only if the stored one is still {@code expected}: a concurrent change or
     * removal of the app wins.
     */
    boolean reseal(UUID ownerId, UUID id, SealedValue expected, SealedValue sealed);

    boolean isUsedByAnAccount(UUID ownerId, UUID id);

    void delete(UUID ownerId, UUID id);

    /** For rotation and provider migration of the vault. */
    List<NetworkApp> listAcrossOwners();
}
