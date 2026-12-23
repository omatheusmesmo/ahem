package dev.omatheusmesmo.ahem.application.port;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import dev.omatheusmesmo.ahem.application.limits.LimitOverrides;

public interface UserLimitRepository {

    /**
     * Locks the user until the end of the transaction, so that what is counted afterwards cannot grow before the
     * caller has added to it.
     *
     * @return {@code false} when the user is gone or being deleted, and may not get anything new
     */
    boolean lockOwner(UUID ownerId);

    Optional<LimitOverrides> find(UUID ownerId);

    void save(UUID ownerId, LimitOverrides overrides, Instant now);

    /** Stored media and its variants. */
    long mediaBytes(UUID ownerId);

    long connectedAccounts(UUID ownerId);

    /**
     * Publications of the user that are scheduled or were published in {@code [from, to)}, other than
     * {@code excludedId}.
     */
    long publicationsBetween(UUID ownerId, Instant from, Instant to, UUID excludedId);
}
