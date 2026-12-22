package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;

import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.application.port.OAuthGrantRepository;
import dev.omatheusmesmo.ahem.domain.OAuthGrant;
import dev.omatheusmesmo.ahem.domain.Role;
import io.quarkus.panache.common.Page;
import io.quarkus.panache.common.Sort;

@ApplicationScoped
class OAuthGrantRepositoryAdapter implements OAuthGrantRepository {

    private final PanacheOAuthGrantRepository grants;

    OAuthGrantRepositoryAdapter(PanacheOAuthGrantRepository grants) {
        this.grants = grants;
    }

    @Override
    @Transactional
    public OAuthGrant save(OAuthGrant grant) {
        OAuthGrantEntity entity = grants.findById(grant.id());
        if (entity == null) {
            entity = new OAuthGrantEntity();
            entity.id = grant.id();
            entity.createdAt = grant.createdAt();
        }
        entity.clientId = grant.clientId();
        entity.clientName = grant.clientName();
        entity.role = grant.role().name();
        entity.resource = grant.resource();
        entity.lastUsedAt = grant.lastUsedAt();
        entity.revokedAt = grant.revokedAt();
        entity.revocationReason = grant.revocationReason();
        grants.persist(entity);
        return toDomain(entity);
    }

    @Override
    @Transactional
    public Optional<OAuthGrant> findById(UUID id) {
        return grants.findByIdOptional(id).map(OAuthGrantRepositoryAdapter::toDomain);
    }

    @Override
    @Transactional
    public List<OAuthGrant> findAll(PageRequest page) {
        return grants.findAll(Sort.descending("createdAt").and("id"))
                .page(Page.of(page.page(), page.size()))
                .stream()
                .map(OAuthGrantRepositoryAdapter::toDomain)
                .toList();
    }

    @Override
    @Transactional
    public void recordUse(UUID id, Instant usedAt, Instant unlessUsedAfter) {
        grants.update("lastUsedAt = ?1 where id = ?2 and (lastUsedAt is null or lastUsedAt < ?3)", usedAt, id,
                unlessUsedAfter);
    }

    @Override
    @Transactional
    public boolean revoke(UUID id, Instant revokedAt, String reason) {
        Optional<OAuthGrantEntity> found = grants.findByIdOptional(id);
        if (found.isEmpty()) {
            return false;
        }
        OAuthGrantEntity entity = found.get();
        if (entity.revokedAt == null) {
            entity.revokedAt = revokedAt;
            entity.revocationReason = reason;
            grants.persist(entity);
        }
        return true;
    }

    @Override
    @Transactional
    public void revokeAll(Instant revokedAt, String reason) {
        grants.update("revokedAt = ?1, revocationReason = ?2 where revokedAt is null", revokedAt, reason);
    }

    private static OAuthGrant toDomain(OAuthGrantEntity entity) {
        return new OAuthGrant(entity.id, entity.clientId, entity.clientName, Role.valueOf(entity.role),
                entity.resource, entity.createdAt, entity.lastUsedAt, entity.revokedAt, entity.revocationReason);
    }
}
