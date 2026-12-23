package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Tuple;
import jakarta.transaction.Transactional;
import jakarta.transaction.Transactional.TxType;

import dev.omatheusmesmo.ahem.domain.MediaPurgedException;

/**
 * Called before a row that points at media is written, in the same transaction. The shared lock keeps the cleanup
 * away until the reference is committed, and an asset that was purged in the meantime is refused.
 */
@ApplicationScoped
class MediaReferenceGuard {

    private final EntityManager entityManager;

    MediaReferenceGuard(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    @Transactional(TxType.MANDATORY)
    void lockAvailable(Collection<UUID> mediaAssetIds) {
        if (mediaAssetIds.isEmpty()) {
            return;
        }
        List<?> rows = entityManager
                .createNativeQuery("select id, purged_at is not null from media_asset where id in (:ids)"
                        + " order by id for share", Tuple.class)
                .setParameter("ids", mediaAssetIds)
                .getResultList();
        rows.stream()
                .map(Tuple.class::cast)
                .filter(row -> Boolean.TRUE.equals(((Tuple) row).get(1, Boolean.class)))
                .findFirst()
                .ifPresent(row -> {
                    throw new MediaPurgedException(((Tuple) row).get(0, UUID.class));
                });
    }
}
