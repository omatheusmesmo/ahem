package dev.omatheusmesmo.ahem.application.port;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.domain.ApiKey;

public interface ApiKeyRepository {

    ApiKey save(ApiKey apiKey);

    Optional<ApiKey> findByIdAndOwner(UUID id, UUID ownerUserId);

    Optional<ApiKey> findByKeyHash(String keyHash);

    /**
     * The keys of one user, ordered from the newest to the oldest, revoked ones included.
     */
    List<ApiKey> findByOwner(UUID ownerUserId, PageRequest page);

    /**
     * The keys of every user. Only for instance-wide checks that run without a request owner, such as the
     * bootstrap key warning; never to answer a request about one user.
     */
    List<ApiKey> findAllOfEveryOwner(PageRequest page);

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

    /**
     * Revokes every key of one user that is not revoked yet.
     *
     * @return how many keys were revoked
     */
    int revokeAllForOwner(UUID ownerUserId, Instant revokedAt);
}
