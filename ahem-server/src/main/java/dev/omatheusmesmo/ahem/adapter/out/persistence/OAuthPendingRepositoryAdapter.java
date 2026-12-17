package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.net.URI;
import java.time.Instant;
import java.util.Optional;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;

import dev.omatheusmesmo.ahem.application.oauth.OAuthPending;
import dev.omatheusmesmo.ahem.application.port.OAuthPendingRepository;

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
        entity.network = authorization.network();
        entity.pkceVerifier = authorization.pkceVerifier();
        entity.redirectUri = authorization.redirectUri().toString();
        entity.createdAt = authorization.createdAt();
        entity.expiresAt = authorization.expiresAt();
        pending.persist(entity);
    }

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

    @Override
    @Transactional
    public int deleteExpired(Instant cutoff) {
        return (int) pending.delete("expiresAt <= ?1", cutoff);
    }

    private static OAuthPending toDomain(OAuthPendingEntity entity) {
        return new OAuthPending(entity.state, entity.network, entity.pkceVerifier,
                URI.create(entity.redirectUri), entity.createdAt, entity.expiresAt);
    }
}
