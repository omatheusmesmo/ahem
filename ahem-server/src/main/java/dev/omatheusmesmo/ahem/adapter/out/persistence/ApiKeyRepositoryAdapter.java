package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;

import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.application.port.ApiKeyRepository;
import dev.omatheusmesmo.ahem.domain.ApiKey;
import dev.omatheusmesmo.ahem.domain.Role;
import io.quarkus.panache.common.Page;
import io.quarkus.panache.common.Sort;

@ApplicationScoped
class ApiKeyRepositoryAdapter implements ApiKeyRepository {

    private static final String ROLE_SEPARATOR = ",";

    private final PanacheApiKeyRepository apiKeys;

    ApiKeyRepositoryAdapter(PanacheApiKeyRepository apiKeys) {
        this.apiKeys = apiKeys;
    }

    @Override
    @Transactional
    public ApiKey save(ApiKey apiKey) {
        ApiKeyEntity entity = apiKeys.findById(apiKey.id());
        if (entity == null) {
            entity = new ApiKeyEntity();
            entity.id = apiKey.id();
            entity.createdAt = apiKey.createdAt();
            entity.ownerUserId = apiKey.ownerUserId();
        }
        entity.name = apiKey.name();
        entity.keyHash = apiKey.keyHash();
        entity.prefix = apiKey.prefix();
        entity.roles = apiKey.roles().stream().sorted().map(Role::name).collect(Collectors.joining(ROLE_SEPARATOR));
        entity.lastUsedAt = apiKey.lastUsedAt();
        entity.expiresAt = apiKey.expiresAt();
        entity.revokedAt = apiKey.revokedAt();
        apiKeys.persist(entity);
        return toDomain(entity);
    }

    @Override
    @Transactional
    public Optional<ApiKey> findByIdAndOwner(UUID id, UUID ownerUserId) {
        return apiKeys.find("id = ?1 and ownerUserId = ?2", id, ownerUserId).firstResultOptional()
                .map(ApiKeyRepositoryAdapter::toDomain);
    }

    @Override
    @Transactional
    public Optional<ApiKey> findByKeyHash(String keyHash) {
        return apiKeys.find("keyHash", keyHash).firstResultOptional().map(ApiKeyRepositoryAdapter::toDomain);
    }

    @Override
    @Transactional
    public List<ApiKey> findByOwner(UUID ownerUserId, PageRequest page) {
        return apiKeys.find("ownerUserId", Sort.descending("createdAt").and("id"), ownerUserId)
                .page(Page.of(page.page(), page.size()))
                .stream()
                .map(ApiKeyRepositoryAdapter::toDomain)
                .toList();
    }

    @Override
    @Transactional
    public List<ApiKey> findAllOfEveryOwner(PageRequest page) {
        return apiKeys.findAll(Sort.descending("createdAt").and("id")).page(Page.of(page.page(), page.size())).stream()
                .map(ApiKeyRepositoryAdapter::toDomain).toList();
    }

    @Override
    @Transactional
    public boolean isEmpty() {
        return apiKeys.count() == 0;
    }

    @Override
    @Transactional
    public void recordUse(UUID id, Instant usedAt, Instant unlessUsedAfter) {
        apiKeys.update("lastUsedAt = ?1 where id = ?2 and (lastUsedAt is null or lastUsedAt < ?3)", usedAt, id,
                unlessUsedAfter);
    }

    @Override
    @Transactional
    public int revokeAllExcept(UUID keep, Instant revokedAt) {
        if (keep == null) {
            return apiKeys.update("revokedAt = ?1 where revokedAt is null", revokedAt);
        }
        return apiKeys.update("revokedAt = ?1 where revokedAt is null and id <> ?2", revokedAt, keep);
    }

    @Override
    @Transactional
    public int revokeAllForOwner(UUID ownerUserId, Instant revokedAt) {
        return apiKeys.update("revokedAt = ?1 where revokedAt is null and ownerUserId = ?2", revokedAt, ownerUserId);
    }

    private static ApiKey toDomain(ApiKeyEntity entity) {
        Set<Role> roles = Arrays.stream(entity.roles.split(ROLE_SEPARATOR)).map(Role::valueOf)
                .collect(Collectors.toUnmodifiableSet());
        return new ApiKey(entity.id, entity.ownerUserId, entity.name, entity.keyHash, entity.prefix, roles, entity.createdAt,
                entity.lastUsedAt, entity.expiresAt, entity.revokedAt);
    }
}
