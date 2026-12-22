package dev.omatheusmesmo.ahem.application.port;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.domain.ApiKey;

public interface ApiKeyRepository {

    ApiKey save(ApiKey apiKey);

    Optional<ApiKey> findById(UUID id);

    Optional<ApiKey> findByKeyHash(String keyHash);

    /**
     * Keys ordered from the newest to the oldest, revoked ones included.
     */
    List<ApiKey> findAll(PageRequest page);

    boolean isEmpty();

    /**
     * Records that the key was used, unless a use after {@code unlessUsedAfter} is already recorded.
     * This keeps a busy client from writing to the database on every request.
     */
    void recordUse(UUID id, Instant usedAt, Instant unlessUsedAfter);

    /**
     * Revokes every key that is not revoked yet, except the given one, which may be {@code null}.
     *
     * @return how many keys were revoked
     */
    int revokeAllExcept(UUID keep, Instant revokedAt);
}
