package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Tuple;
import jakarta.transaction.Transactional;
import jakarta.transaction.Transactional.TxType;

import dev.omatheusmesmo.ahem.application.port.MediaPurgeRepository;
import dev.omatheusmesmo.ahem.application.tenancy.AcrossOwners;

/**
 * Candidates are locked first and checked again by a second statement, whose snapshot sees every reference that was
 * committed before the lock. Whoever adds a reference afterwards waits for the lock in {@link MediaReferenceGuard}
 * and then finds the asset purged.
 */
@ApplicationScoped
class MediaPurgeRepositoryAdapter implements MediaPurgeRepository {

    private static final String ELIGIBLE = """
            a.purged_at is null
            and (
                (
                    a.last_uploaded_at < :published
                    and exists (select 1 from publication_item_media m where m.media_asset_id = a.id)
                    and not exists (
                        select 1 from publication_item_media m
                        join publication_item i on i.id = m.item_id
                        join publication p on p.id = i.publication_id
                        where m.media_asset_id = a.id
                          and (p.status not in ('PUBLISHED', 'CANCELLED')
                               or coalesce(p.published_at, p.updated_at) >= :published))
                )
                or (
                    a.last_uploaded_at < :unused
                    and not exists (select 1 from publication_item_media m where m.media_asset_id = a.id)
                )
            )
            and not exists (
                select 1 from post_composition c
                where c.post_id in (
                        select cm.post_id from post_composition_media cm where cm.media_asset_id = a.id
                        union
                        select t.post_id from post_composition_target_media tm
                        join post_composition_target t on t.id = tm.target_id
                        where tm.media_asset_id = a.id
                        union
                        select t.post_id from post_composition_target_item_media im
                        join post_composition_target_item i on i.id = im.item_id
                        join post_composition_target t on t.id = i.target_id
                        where im.media_asset_id = a.id)
                  and not coalesce((
                        select bool_and(p.status in ('PUBLISHED', 'CANCELLED'))
                               and max(coalesce(p.published_at, p.updated_at)) >= c.updated_at
                               and max(coalesce(p.published_at, p.updated_at)) < :published
                        from publication p where p.post_id = c.post_id), false)
            )
            """;

    private static final String LOCK_NAMESPACE = "hashtextextended('ahem.media:' || cast(:owner as text), 0)";

    private final EntityManager entityManager;

    MediaPurgeRepositoryAdapter(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    @Override
    @Transactional(TxType.MANDATORY)
    public void holdFiles(UUID ownerId) {
        entityManager.createNativeQuery("select count(*) from (select pg_advisory_xact_lock_shared("
                + LOCK_NAMESPACE + ")) held", Long.class)
                .setParameter("owner", ownerId)
                .getSingleResult();
    }

    @Override
    @Transactional(TxType.MANDATORY)
    public boolean tryReserveForDeletion(UUID ownerId) {
        return Boolean.TRUE.equals(entityManager
                .createNativeQuery("select pg_try_advisory_xact_lock(" + LOCK_NAMESPACE + ")", Boolean.class)
                .setParameter("owner", ownerId)
                .getSingleResult());
    }

    @AcrossOwners
    @Override
    @Transactional(TxType.MANDATORY)
    public Purged purge(Instant publishedCutoff, Instant unusedCutoff, Instant now, int limit) {
        List<UUID> locked = uuids(entityManager
                .createNativeQuery("select a.id from media_asset a where " + ELIGIBLE
                        + " order by a.last_uploaded_at, a.id limit :limit for update of a skip locked", UUID.class)
                .setParameter("published", publishedCutoff)
                .setParameter("unused", unusedCutoff)
                .setParameter("limit", limit)
                .getResultList());
        if (locked.isEmpty()) {
            return new Purged(0, 0, 0);
        }
        List<?> eligible = entityManager
                .createNativeQuery("select a.id, a.owner_user_id, a.storage_path, a.size_bytes from media_asset a"
                        + " where a.id in (:ids) and " + ELIGIBLE, Tuple.class)
                .setParameter("ids", locked)
                .setParameter("published", publishedCutoff)
                .setParameter("unused", unusedCutoff)
                .getResultList();
        Map<String, UUID> files = new HashMap<>();
        Map<String, Long> sizes = new HashMap<>();
        List<UUID> ids = eligible.stream().map(Tuple.class::cast).map(row -> {
            files.put(row.get(2, String.class), row.get(1, UUID.class));
            sizes.put(row.get(2, String.class), row.get(3, Long.class));
            return row.get(0, UUID.class);
        }).toList();
        if (ids.isEmpty()) {
            return new Purged(0, 0, 0);
        }
        removeVariants(ids, files, sizes);
        files.forEach(this::queue);
        entityManager.createNativeQuery("update media_asset set purged_at = :now where id in (:ids)")
                .setParameter("now", now)
                .setParameter("ids", ids)
                .executeUpdate();
        entityManager.clear();
        return new Purged(ids.size(), files.size(), sizes.values().stream().mapToLong(Long::longValue).sum());
    }

    private void removeVariants(List<UUID> ids, Map<String, UUID> files, Map<String, Long> sizes) {
        entityManager.createNativeQuery("""
                select v.storage_path, a.owner_user_id, v.size_bytes from media_variant v
                join media_asset a on a.id = v.asset_id where v.asset_id in (:ids)
                """, Tuple.class)
                .setParameter("ids", ids)
                .getResultList()
                .stream()
                .map(Tuple.class::cast)
                .forEach(row -> {
                    files.put(((Tuple) row).get(0, String.class), ((Tuple) row).get(1, UUID.class));
                    sizes.put(((Tuple) row).get(0, String.class), ((Tuple) row).get(2, Long.class));
                });
        entityManager.createNativeQuery("delete from media_variant where asset_id in (:ids)")
                .setParameter("ids", ids)
                .executeUpdate();
    }

    private void queue(String storagePath, UUID ownerId) {
        entityManager.createNativeQuery("""
                insert into media_file_deletion (storage_path, owner_user_id) values (:path, :owner)
                on conflict (storage_path) do nothing
                """)
                .setParameter("path", storagePath)
                .setParameter("owner", ownerId)
                .executeUpdate();
    }

    @AcrossOwners
    @Override
    @Transactional
    public List<QueuedFile> queuedAfter(String path, int limit) {
        return entityManager
                .createNativeQuery("select storage_path, owner_user_id from media_file_deletion"
                        + " where storage_path > :after order by storage_path limit :limit", Tuple.class)
                .setParameter("after", path)
                .setParameter("limit", limit)
                .getResultList()
                .stream()
                .map(Tuple.class::cast)
                .map(row -> new QueuedFile(((Tuple) row).get(0, String.class), ((Tuple) row).get(1, UUID.class)))
                .toList();
    }

    @AcrossOwners
    @Override
    @Transactional(TxType.MANDATORY)
    public void removeFromQueue(String storagePath) {
        entityManager.createNativeQuery("delete from media_file_deletion where storage_path = :path")
                .setParameter("path", storagePath)
                .executeUpdate();
    }

    private static List<UUID> uuids(List<?> rows) {
        return rows.stream().map(UUID.class::cast).toList();
    }
}
