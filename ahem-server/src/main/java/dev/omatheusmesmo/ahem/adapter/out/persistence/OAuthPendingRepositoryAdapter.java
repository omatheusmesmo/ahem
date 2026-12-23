package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.net.URI;
import java.util.Optional;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;

import dev.omatheusmesmo.ahem.application.oauth.OAuthPending;
import dev.omatheusmesmo.ahem.application.port.OAuthPendingRepository;
import dev.omatheusmesmo.ahem.application.tenancy.AcrossOwners;

@ApplicationScoped
class OAuthPendingRepositoryAdapter implements OAuthPendingRepository {

    private final PanacheOAuthPendingRepository pending;

    OAuthPendingRepositoryAdapter(PanacheOAuthPendingRepository pending) {
        this.pending = pending;
    }

    @Override
    @Transactional
    public void save(OAuthPending authorization) {
        OAuthPendingEntity entity = new OAuthPendingEntity();
        entity.state = authorization.state();
        entity.ownerUserId = authorization.ownerId();
        entity.networkAppId = authorization.networkAppId();
        entity.network = authorization.network();
        entity.pkceVerifier = authorization.pkceVerifier();
        entity.redirectUri = authorization.redirectUri().toString();
        entity.createdAt = authorization.createdAt();
        entity.expiresAt = authorization.expiresAt();
        pending.persist(entity);
    }

    @AcrossOwners
    @Override
    @Transactional
    public Optional<OAuthPending> find(String state) {
        return pending.findByIdOptional(state).map(OAuthPendingRepositoryAdapter::toDomain);
    }

    @AcrossOwners
    @Override
    @Transactional
    public Optional<OAuthPending> consume(String state) {
        OAuthPendingEntity entity = pending.findById(state);
        if (entity == null) {
            return Optional.empty();
        }
        OAuthPending result = toDomain(entity);
        pending.delete(entity);
        pending.flush();
        return Optional.of(result);
    }

    private static OAuthPending toDomain(OAuthPendingEntity entity) {
        return new OAuthPending(entity.state, entity.ownerUserId, entity.network, entity.pkceVerifier,
                URI.create(entity.redirectUri), entity.createdAt, entity.expiresAt,
                entity.networkAppId);
    }
}
