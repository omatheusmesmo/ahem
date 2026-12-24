package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;

import dev.omatheusmesmo.ahem.application.port.NetworkAppRepository;
import dev.omatheusmesmo.ahem.application.tenancy.AcrossOwners;
import dev.omatheusmesmo.ahem.application.vault.SealedValue;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.NetworkApp;
import io.quarkus.panache.common.Sort;

@ApplicationScoped
class NetworkAppRepositoryAdapter implements NetworkAppRepository {

    private final PanacheNetworkAppRepository apps;
    private final PanacheSocialAccountRepository accounts;

    NetworkAppRepositoryAdapter(PanacheNetworkAppRepository apps, PanacheSocialAccountRepository accounts) {
        this.apps = apps;
        this.accounts = accounts;
    }

    @Override
    @Transactional
    public void save(NetworkApp app, SealedValue secret) {
        NetworkAppEntity entity = apps.findById(app.id());
        if (entity == null) {
            entity = new NetworkAppEntity();
            entity.id = app.id();
            entity.ownerUserId = app.ownerId();
            entity.network = app.network();
            entity.createdAt = app.createdAt();
        }
        entity.clientId = app.clientId();
        entity.configurationId = app.configurationId();
        entity.provider = secret.provider();
        entity.secretCiphertext = secret.ciphertext();
        entity.secretNonce = secret.nonce();
        entity.keyVersion = secret.keyVersion();
        entity.updatedAt = app.updatedAt();
        apps.persist(entity);
    }

    @Override
    @Transactional
    public Optional<NetworkApp> findByNetwork(UUID ownerId, Network network) {
        return apps.find("ownerUserId = ?1 and network = ?2", ownerId, network).firstResultOptional()
                .map(NetworkAppRepositoryAdapter::toDomain);
    }

    @Override
    @Transactional
    public Optional<NetworkApp> findById(UUID ownerId, UUID id) {
        return findEntity(ownerId, id).map(NetworkAppRepositoryAdapter::toDomain);
    }

    @Override
    @Transactional
    public List<NetworkApp> list(UUID ownerId) {
        return apps.find("ownerUserId", Sort.ascending("network"), ownerId).stream()
                .map(NetworkAppRepositoryAdapter::toDomain)
                .toList();
    }

    @Override
    @Transactional
    public Optional<SealedValue> findSecret(UUID ownerId, UUID id) {
        return findEntity(ownerId, id).map(entity -> new SealedValue(entity.provider, entity.secretCiphertext,
                entity.secretNonce, entity.keyVersion));
    }

    @Override
    @Transactional
    public boolean reseal(UUID ownerId, UUID id, SealedValue expected, SealedValue sealed) {
        return apps.update("provider = ?1, secretCiphertext = ?2, secretNonce = ?3, keyVersion = ?4 "
                + "where id = ?5 and ownerUserId = ?6 and secretNonce = ?7", sealed.provider(), sealed.ciphertext(),
                sealed.nonce(), sealed.keyVersion(), id, ownerId, expected.nonce()) == 1;
    }

    @Override
    @Transactional
    public boolean isUsedByAnAccount(UUID ownerId, UUID id) {
        return accounts.count("ownerUserId = ?1 and networkAppId = ?2", ownerId, id) > 0;
    }

    @Override
    @Transactional
    public void delete(UUID ownerId, UUID id) {
        apps.delete("id = ?1 and ownerUserId = ?2", id, ownerId);
    }

    @AcrossOwners
    @Override
    @Transactional
    public List<NetworkApp> listAcrossOwners() {
        return apps.listAll().stream().map(NetworkAppRepositoryAdapter::toDomain).toList();
    }

    private Optional<NetworkAppEntity> findEntity(UUID ownerId, UUID id) {
        return apps.find("id = ?1 and ownerUserId = ?2", id, ownerId).firstResultOptional();
    }

    private static NetworkApp toDomain(NetworkAppEntity entity) {
        return new NetworkApp(entity.id, entity.ownerUserId, entity.network, entity.clientId, entity.configurationId,
                entity.createdAt, entity.updatedAt);
    }
}
