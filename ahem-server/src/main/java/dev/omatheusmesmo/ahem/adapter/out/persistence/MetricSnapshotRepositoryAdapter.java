package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;

import dev.omatheusmesmo.ahem.application.port.MetricSnapshotRepository;
import dev.omatheusmesmo.ahem.application.tenancy.AcrossOwners;
import dev.omatheusmesmo.ahem.domain.MetricSnapshot;
import dev.omatheusmesmo.ahem.domain.MetricSource;
import dev.omatheusmesmo.ahem.domain.MetricValues;
import dev.omatheusmesmo.ahem.domain.Network;
import io.quarkus.panache.common.Sort;

@ApplicationScoped
class MetricSnapshotRepositoryAdapter implements MetricSnapshotRepository {

    private final PanacheMetricSnapshotRepository snapshots;
    private final EntityManager entityManager;

    MetricSnapshotRepositoryAdapter(PanacheMetricSnapshotRepository snapshots, EntityManager entityManager) {
        this.snapshots = snapshots;
        this.entityManager = entityManager;
    }

    @Override
    @Transactional
    public MetricSnapshot save(UUID ownerId, MetricSnapshot snapshot) {
        MetricSnapshotEntity entity = new MetricSnapshotEntity();
        entity.id = snapshot.id();
        entity.ownerUserId = ownerId;
        entity.publicationId = snapshot.publicationId();
        entity.capturedAt = snapshot.capturedAt();
        entity.reconfirmedAt = snapshot.capturedAt();
        entity.hoursAfterPublish = snapshot.hoursAfterPublish();
        MetricValues values = snapshot.values();
        entity.impressions = values.impressions();
        entity.likes = values.likes();
        entity.comments = values.comments();
        entity.reposts = values.reposts();
        entity.saves = values.saves();
        entity.profileVisits = values.profileVisits();
        entity.follows = values.follows();
        entity.linkClicks = values.linkClicks();
        entity.videoViews = values.videoViews();
        entity.avgWatchSeconds = values.avgWatchSeconds();
        entity.source = snapshot.source();
        entity.note = snapshot.note();
        snapshots.persistAndFlush(entity);
        return toDomain(entity);
    }

    @Override
    @Transactional
    public List<MetricSnapshot> findByPublication(UUID ownerId, UUID publicationId) {
        return snapshots.list("publicationId = ?1 and ownerUserId = ?2", Sort.by("capturedAt").and("id"),
                publicationId, ownerId).stream()
                .map(MetricSnapshotRepositoryAdapter::toDomain)
                .toList();
    }

    @Override
    @Transactional
    public List<MetricSnapshot> findByPublications(UUID ownerId, Collection<UUID> publicationIds) {
        if (publicationIds == null || publicationIds.isEmpty()) {
            return List.of();
        }
        return entityManager.createQuery("""
                select m from MetricSnapshotEntity m
                where m.publicationId in :publicationIds
                  and m.ownerUserId = :owner
                order by m.capturedAt asc, m.id asc
                """, MetricSnapshotEntity.class)
                .setParameter("publicationIds", publicationIds)
                .setParameter("owner", ownerId)
                .getResultList().stream()
                .map(MetricSnapshotRepositoryAdapter::toDomain)
                .toList();
    }

    @AcrossOwners
    @Override
    @Transactional
    public int deleteNonManualByAccountAcrossOwners(UUID accountId) {
        return entityManager.createQuery("""
                delete from MetricSnapshotEntity m
                where m.source <> :manual
                  and m.publicationId in (
                      select p.id from PublicationEntity p where p.accountId = :accountId
                  )
                """)
                .setParameter("manual", MetricSource.MANUAL)
                .setParameter("accountId", accountId)
                .executeUpdate();
    }

    @AcrossOwners
    @Override
    @Transactional
    public int deleteNonManualByPublicationAcrossOwners(UUID publicationId) {
        return entityManager.createQuery("""
                delete from MetricSnapshotEntity m
                where m.source <> :manual
                  and m.publicationId = :publicationId
                """)
                .setParameter("manual", MetricSource.MANUAL)
                .setParameter("publicationId", publicationId)
                .executeUpdate();
    }

    @AcrossOwners
    @Override
    @Transactional
    public List<MetricSnapshot> findStaleApiSnapshotsByNetworkAcrossOwners(Network network, Instant cutoff, int limit) {
        return entityManager.createQuery("""
                select m from MetricSnapshotEntity m
                where m.source = :api
                  and coalesce(m.reconfirmedAt, m.capturedAt) <= :cutoff
                  and m.publicationId in (
                      select p.id from PublicationEntity p where p.network = :network
                  )
                order by row_number() over (
                             partition by m.ownerUserId order by coalesce(m.reconfirmedAt, m.capturedAt), m.id),
                         coalesce(m.reconfirmedAt, m.capturedAt), m.id
                """, MetricSnapshotEntity.class)
                .setParameter("api", MetricSource.API)
                .setParameter("cutoff", cutoff)
                .setParameter("network", network)
                .setMaxResults(limit)
                .getResultList().stream()
                .map(MetricSnapshotRepositoryAdapter::toDomain)
                .toList();
    }

    @AcrossOwners
    @Override
    @Transactional
    public int markReconfirmedAcrossOwners(Collection<UUID> snapshotIds, Instant reconfirmedAt) {
        if (snapshotIds == null || snapshotIds.isEmpty()) {
            return 0;
        }
        return entityManager.createQuery("""
                update MetricSnapshotEntity m
                set m.reconfirmedAt = :reconfirmedAt
                where m.id in :snapshotIds
                """)
                .setParameter("reconfirmedAt", reconfirmedAt)
                .setParameter("snapshotIds", snapshotIds)
                .executeUpdate();
    }

    private static MetricSnapshot toDomain(MetricSnapshotEntity entity) {
        MetricValues values = new MetricValues(
                entity.impressions,
                entity.likes,
                entity.comments,
                entity.reposts,
                entity.saves,
                entity.profileVisits,
                entity.follows,
                entity.linkClicks,
                entity.videoViews,
                entity.avgWatchSeconds);
        return new MetricSnapshot(
                entity.id,
                entity.publicationId,
                entity.capturedAt,
                entity.hoursAfterPublish,
                values,
                entity.source,
                entity.note);
    }
}
