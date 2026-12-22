package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.LockModeType;
import jakarta.transaction.Transactional;

import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.application.port.SocialAccountRepository;
import dev.omatheusmesmo.ahem.domain.AccountStatus;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.SocialAccount;
import io.quarkus.panache.common.Page;
import io.quarkus.panache.common.Sort;

@ApplicationScoped
class SocialAccountRepositoryAdapter implements SocialAccountRepository {

    private final PanacheSocialAccountRepository accounts;

    SocialAccountRepositoryAdapter(PanacheSocialAccountRepository accounts) {
        this.accounts = accounts;
    }

    @Override
    @Transactional
    public SocialAccount save(SocialAccount account) {
        SocialAccountEntity entity = accounts.findById(account.id());
        if (entity == null) {
            entity = new SocialAccountEntity();
            entity.id = account.id();
            entity.ownerUserId = account.ownerId();
            entity.createdAt = account.createdAt();
        }
        entity.network = account.network();
        entity.externalId = account.externalId();
        entity.handle = account.handle();
        entity.displayName = account.displayName();
        entity.status = account.status();
        entity.updatedAt = account.updatedAt();
        entity.grantedScopes = account.grantedScopes();
        accounts.persist(entity);
        return toDomain(entity);
    }

    @Override
    @Transactional
    public Optional<SocialAccount> findById(UUID ownerId, UUID id) {
        return accounts.find("id = ?1 and ownerUserId = ?2", id, ownerId).firstResultOptional()
                .map(SocialAccountRepositoryAdapter::toDomain);
    }

    @Override
    @Transactional
    public Optional<SocialAccount> findByIdForUpdateAcrossOwners(UUID id) {
        return accounts.findByIdOptional(id, LockModeType.PESSIMISTIC_WRITE)
                .map(SocialAccountRepositoryAdapter::toDomain);
    }

    @Override
    @Transactional
    public Optional<SocialAccount> findByNetworkAndExternalId(UUID ownerId, Network network, String externalId) {
        return accounts.find("ownerUserId = ?1 and network = ?2 and externalId = ?3", ownerId, network, externalId)
                .firstResultOptional()
                .map(SocialAccountRepositoryAdapter::toDomain);
    }

    @Override
    @Transactional
    public List<SocialAccount> list(UUID ownerId, PageRequest page) {
        return accounts.find("ownerUserId", Sort.descending("createdAt").and("id"), ownerId)
                .page(Page.of(page.page(), page.size()))
                .stream()
                .map(SocialAccountRepositoryAdapter::toDomain)
                .toList();
    }

    @Override
    @Transactional
    public List<SocialAccount> listActiveByNetwork(UUID ownerId, Network network) {
        return accounts.find("ownerUserId = ?1 and network = ?2 and status = ?3", ownerId, network,
                AccountStatus.ACTIVE)
                .stream()
                .map(SocialAccountRepositoryAdapter::toDomain)
                .toList();
    }

    @Override
    @Transactional
    public List<SocialAccount> listByStatus(UUID ownerId, AccountStatus status, PageRequest page) {
        return accounts.find("ownerUserId = ?1 and status = ?2", Sort.ascending("createdAt").and("id"), ownerId,
                status)
                .page(Page.of(page.page(), page.size()))
                .stream()
                .map(SocialAccountRepositoryAdapter::toDomain)
                .toList();
    }

    @Override
    @Transactional
    public boolean deleteById(UUID ownerId, UUID id) {
        return accounts.delete("id = ?1 and ownerUserId = ?2", id, ownerId) > 0;
    }

    @Override
    @Transactional
    public Optional<SocialAccount> findByIdAcrossOwners(UUID id) {
        return accounts.findByIdOptional(id).map(SocialAccountRepositoryAdapter::toDomain);
    }

    @Override
    @Transactional
    public List<SocialAccount> listAcrossOwners(PageRequest page) {
        return accounts.findAll(Sort.descending("createdAt").and("id"))
                .page(Page.of(page.page(), page.size()))
                .stream()
                .map(SocialAccountRepositoryAdapter::toDomain)
                .toList();
    }

    @Override
    @Transactional
    public boolean isConnectedByAnotherOwnerAcrossOwners(UUID ownerId, Network network, String externalId) {
        return accounts.count("ownerUserId <> ?1 and network = ?2 and externalId = ?3", ownerId, network,
                externalId) > 0;
    }

    private static SocialAccount toDomain(SocialAccountEntity entity) {
        return new SocialAccount(entity.id, entity.ownerUserId, entity.network, entity.externalId, entity.handle,
                entity.displayName,
                entity.status, entity.createdAt, entity.updatedAt, entity.grantedScopes);
    }
}
