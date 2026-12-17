package io.github.omatheusmesmo.ahem.adapter.out.persistence;

import java.util.Optional;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;

import io.github.omatheusmesmo.ahem.application.port.SocialAccountRepository;
import io.github.omatheusmesmo.ahem.domain.Network;
import io.github.omatheusmesmo.ahem.domain.SocialAccount;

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
    public Optional<SocialAccount> findByNetworkAndExternalId(Network network, String externalId) {
        return accounts.find("network = ?1 and externalId = ?2", network, externalId).firstResultOptional()
                .map(SocialAccountRepositoryAdapter::toDomain);
    }

    private static SocialAccount toDomain(SocialAccountEntity entity) {
        return new SocialAccount(entity.id, entity.network, entity.externalId, entity.handle, entity.displayName,
                entity.status, entity.createdAt, entity.updatedAt);
    }
}
