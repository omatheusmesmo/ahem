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
    public Optional<SocialAccount> findById(UUID id) {
        return accounts.findByIdOptional(id).map(SocialAccountRepositoryAdapter::toDomain);
    }

    @Override
    @Transactional
    public Optional<SocialAccount> findByIdForUpdate(UUID id) {
        return accounts.findByIdOptional(id, LockModeType.PESSIMISTIC_WRITE)
                .map(SocialAccountRepositoryAdapter::toDomain);
    }

    @Override
    @Transactional
    public Optional<SocialAccount> findByNetworkAndExternalId(Network network, String externalId) {
        return accounts.find("network = ?1 and externalId = ?2", network, externalId).firstResultOptional()
                .map(SocialAccountRepositoryAdapter::toDomain);
    }

    @Override
    @Transactional
    public List<SocialAccount> list(PageRequest page) {
        return accounts.findAll(Sort.descending("createdAt").and("id"))
                .page(Page.of(page.page(), page.size()))
                .stream()
                .map(SocialAccountRepositoryAdapter::toDomain)
                .toList();
    }

    @Override
    @Transactional
    public List<SocialAccount> listActiveByNetwork(Network network) {
        return accounts.find("network = ?1 and status = ?2", network, AccountStatus.ACTIVE).stream()
                .map(SocialAccountRepositoryAdapter::toDomain)
                .toList();
    }

    @Override
    @Transactional
    public List<SocialAccount> listByStatus(AccountStatus status, PageRequest page) {
        return accounts.find("status", Sort.ascending("createdAt").and("id"), status)
                .page(Page.of(page.page(), page.size()))
                .stream()
                .map(SocialAccountRepositoryAdapter::toDomain)
                .toList();
    }

    @Override
    @Transactional
    public boolean deleteById(UUID id) {
        return accounts.deleteById(id);
    }

    private static SocialAccount toDomain(SocialAccountEntity entity) {
        return new SocialAccount(entity.id, entity.network, entity.externalId, entity.handle, entity.displayName,
                entity.status, entity.createdAt, entity.updatedAt, entity.grantedScopes);
    }
}
