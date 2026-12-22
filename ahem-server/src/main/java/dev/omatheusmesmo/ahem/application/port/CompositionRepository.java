package dev.omatheusmesmo.ahem.application.port;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import dev.omatheusmesmo.ahem.application.ConcurrentUpdateException;
import dev.omatheusmesmo.ahem.domain.Composition;

public interface CompositionRepository {

    Optional<Composition> find(UUID ownerId, UUID postId);

    /** Like {@link #find} and keeps the composition locked until the transaction ends. */
    Optional<Composition> findForUpdate(UUID ownerId, UUID postId);

    /**
     * Stores the composition of a post of the owner and returns it with its new revision.
     *
     * @throws ConcurrentUpdateException when the stored revision is not the one of the given composition
     */
    Composition save(UUID ownerId, Composition composition, Instant now);

    boolean referencesMedia(UUID ownerId, UUID mediaAssetId);
}
