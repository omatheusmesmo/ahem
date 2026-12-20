package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;

import dev.omatheusmesmo.ahem.application.port.MetricSnapshotRepository;
import dev.omatheusmesmo.ahem.domain.MetricSnapshot;
import dev.omatheusmesmo.ahem.domain.MetricSource;
import dev.omatheusmesmo.ahem.domain.MetricValues;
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
    public MetricSnapshot save(MetricSnapshot snapshot) {
        MetricSnapshotEntity entity = new MetricSnapshotEntity();
        entity.id = snapshot.id();
        entity.publicationId = snapshot.publicationId();
        entity.capturedAt = snapshot.capturedAt();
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
    public List<MetricSnapshot> findByPublication(UUID publicationId) {
        return snapshots.list("publicationId", Sort.by("capturedAt").and("id"), publicationId).stream()
                .map(MetricSnapshotRepositoryAdapter::toDomain)
                .toList();
    }

    @Override
    @Transactional
    public List<MetricSnapshot> findByPublications(Collection<UUID> publicationIds) {
        if (publicationIds == null || publicationIds.isEmpty()) {
            return List.of();
        }
        return entityManager.createQuery("""
                select m from MetricSnapshotEntity m
                where m.publicationId in :publicationIds
                order by m.capturedAt asc, m.id asc
                """, MetricSnapshotEntity.class)
                .setParameter("publicationIds", publicationIds)
                .getResultList().stream()
                .map(MetricSnapshotRepositoryAdapter::toDomain)
                .toList();
    }

    @Override
    @Transactional
    public int deleteNonManualByAccount(UUID accountId) {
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
