package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Event;
import jakarta.persistence.EntityManager;
import jakarta.persistence.OptimisticLockException;
import jakarta.persistence.PersistenceException;
import jakarta.persistence.TypedQuery;
import jakarta.transaction.Transactional;

import dev.omatheusmesmo.ahem.application.ConcurrentUpdateException;
import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.application.port.PublicationRepository;
import dev.omatheusmesmo.ahem.application.publishing.PublicationSaved;
import dev.omatheusmesmo.ahem.application.tenancy.AcrossOwners;
import dev.omatheusmesmo.ahem.domain.MetricSource;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Publication;
import dev.omatheusmesmo.ahem.domain.PublicationItem;
import dev.omatheusmesmo.ahem.domain.PublicationItemMedia;
import dev.omatheusmesmo.ahem.domain.PublicationStatus;
import dev.omatheusmesmo.ahem.domain.UserStatus;
import io.quarkus.panache.common.Page;
import io.quarkus.panache.common.Sort;

@ApplicationScoped
class PublicationRepositoryAdapter implements PublicationRepository {

    private static final String COMPOSED_ACCOUNT_INDEX = "uq_publication_composed_account";

    private final PanachePublicationRepository publications;
    private final EntityManager entityManager;
    private final Event<PublicationSaved> saved;

    private final MediaReferenceGuard media;

    PublicationRepositoryAdapter(PanachePublicationRepository publications, EntityManager entityManager,
            Event<PublicationSaved> saved, MediaReferenceGuard media) {
        this.saved = saved;
        this.media = media;
        this.publications = publications;
        this.entityManager = entityManager;
    }

    /**
     * The version is checked twice: against the row as it is read here, which catches a publication that
     * was already stale when it arrived, and by Hibernate in the {@code where version = ?} of the update,
     * which catches a transaction that committed between this read and this flush.
     */
    @Override
    @Transactional
    public Publication save(Publication publication) {
        PublicationEntity entity = publications.findById(publication.id());
        PublicationStatus previous = entity == null ? null : entity.status;
        if (entity == null) {
            entity = new PublicationEntity();
            entity.id = publication.id();
            entity.ownerUserId = publication.ownerId();
            entity.createdAt = publication.createdAt();
        } else if (!entity.ownerUserId.equals(publication.ownerId())) {
            throw new IllegalStateException("Publication " + publication.id() + " belongs to another user");
        } else if (publication.version() == null || publication.version() != entity.version) {
            throw new ConcurrentUpdateException("Publication", publication.id());
        }
        lockMedia(publication);
        copy(publication, entity);
        try {
            publications.persistAndFlush(entity);
        } catch (OptimisticLockException stale) {
            throw new ConcurrentUpdateException("Publication", publication.id());
        } catch (PersistenceException failure) {
            boolean raced = ConstraintViolations.in(failure)
                    .filter(violation -> COMPOSED_ACCOUNT_INDEX.equals(violation.getConstraintName()))
                    .isPresent();
            if (!raced) {
                throw failure;
            }
            throw new ConcurrentUpdateException("Publication", publication.id());
        }
        if (previous != publication.status()) {
            saved.fire(new PublicationSaved(publication.id(), publication.accountId(), publication.ownerId(),
                    publication.network(), previous,
                    publication.status(), publication.failureReason()));
        }
        return toDomain(entity);
    }

    /** A publication that can still be sent must not point at a file that the cleanup removed. */
    private void lockMedia(Publication publication) {
        if (publication.status() == PublicationStatus.PUBLISHED
                || publication.status() == PublicationStatus.CANCELLED) {
            return;
        }
        media.lockAvailable(publication.items().stream()
                .flatMap(item -> item.media().stream())
                .map(PublicationItemMedia::mediaAssetId)
                .toList());
    }

    @Override
    @Transactional
    public Optional<Publication> findById(UUID ownerId, UUID id) {
        return publications.find("id = ?1 and ownerUserId = ?2", id, ownerId).firstResultOptional()
                .map(PublicationRepositoryAdapter::toDomain);
    }

    @AcrossOwners
    @Override
    @Transactional
    public Optional<Publication> findByIdAcrossOwners(UUID id) {
        return publications.findByIdOptional(id).map(PublicationRepositoryAdapter::toDomain);
    }

    @Override
    @Transactional
    public List<Publication> findByIds(UUID ownerId, Collection<UUID> ids) {
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }
        return publications.list("id in ?1 and ownerUserId = ?2", ids, ownerId).stream()
                .map(PublicationRepositoryAdapter::toDomain).toList();
    }

    @Override
    @Transactional
    public List<Publication> findByPost(UUID ownerId, UUID postId, PageRequest page) {
        return publications.find("postId = ?1 and ownerUserId = ?2", Sort.by("createdAt").and("id"), postId, ownerId)
                .page(Page.of(page.page(), page.size())).stream().map(PublicationRepositoryAdapter::toDomain).toList();
    }

    @Override
    @Transactional
    public List<Publication> findComposedByPost(UUID ownerId, UUID postId) {
        return publications.find("postId = ?1 and ownerUserId = ?2 and compositionRevision is not null",
                Sort.by("createdAt").and("id"), postId, ownerId).stream()
                .map(PublicationRepositoryAdapter::toDomain).toList();
    }

    @Override
    @Transactional
    public SearchPage search(UUID ownerId, Filter filter, Cursor cursor, int size) {
        if (size < 1 || size > PageRequest.MAX_SIZE) {
            throw new IllegalArgumentException("size must be between 1 and " + PageRequest.MAX_SIZE + ", got " + size);
        }
        StringBuilder jpql = new StringBuilder("select p from PublicationEntity p");
        List<String> where = new ArrayList<>();
        Map<String, Object> params = new HashMap<>();
        where.add("p.ownerUserId = :owner");
        params.put("owner", ownerId);
        if (filter.seriesSlug() != null) {
            jpql.append(" join PostEntity post on post.id = p.postId");
            jpql.append(" join SeriesEntity series on series.id = post.seriesId");
            where.add("series.slug = :seriesSlug and series.ownerUserId = p.ownerUserId");
            params.put("seriesSlug", filter.seriesSlug());
        }
        if (filter.status() != null) {
            where.add("p.status = :status");
            params.put("status", filter.status());
        }
        if (filter.network() != null) {
            where.add("p.network = :network");
            params.put("network", filter.network());
        }
        if (filter.accountId() != null) {
            where.add("p.accountId = :accountId");
            params.put("accountId", filter.accountId());
        }
        if (filter.from() != null) {
            where.add("p.scheduledAt >= :from");
            params.put("from", filter.from());
        }
        if (filter.to() != null) {
            where.add("p.scheduledAt <= :to");
            params.put("to", filter.to());
        }
        if (cursor != null) {
            where.add("(p.createdAt < :cursorCreatedAt or (p.createdAt = :cursorCreatedAt and p.id < :cursorId))");
            params.put("cursorCreatedAt", cursor.createdAt());
            params.put("cursorId", cursor.id());
        }
        if (!where.isEmpty()) {
            jpql.append(" where ").append(String.join(" and ", where));
        }
        jpql.append(" order by p.createdAt desc, p.id desc");

        TypedQuery<PublicationEntity> query = entityManager.createQuery(jpql.toString(), PublicationEntity.class);
        params.forEach(query::setParameter);
        query.setMaxResults(size + 1);
        List<PublicationEntity> rows = query.getResultList();

        boolean hasMore = rows.size() > size;
        List<PublicationEntity> pageRows = hasMore ? rows.subList(0, size) : rows;
        List<Publication> domainItems = pageRows.stream().map(PublicationRepositoryAdapter::toDomain).toList();
        Cursor nextCursor = hasMore && !domainItems.isEmpty()
                ? new Cursor(domainItems.getLast().createdAt(), domainItems.getLast().id())
                : null;
        return new SearchPage(domainItems, nextCursor);
    }

    @Override
    @Transactional
    public List<Publication> findScheduledForBulkApprove(UUID ownerId, String seriesSlug, Instant from, Instant to, int limit) {
        StringBuilder jpql = new StringBuilder("""
                select p from PublicationEntity p
                join PostEntity post on post.id = p.postId
                join SeriesEntity series on series.id = post.seriesId
                where series.slug = :seriesSlug
                  and series.ownerUserId = :owner
                  and p.ownerUserId = :owner
                  and p.status = :status
                """);
        Map<String, Object> params = new HashMap<>();
        params.put("seriesSlug", seriesSlug);
        params.put("owner", ownerId);
        params.put("status", PublicationStatus.SCHEDULED);
        if (from != null) {
            jpql.append(" and p.scheduledAt >= :from");
            params.put("from", from);
        }
        if (to != null) {
            jpql.append(" and p.scheduledAt <= :to");
            params.put("to", to);
        }
        jpql.append(" order by p.scheduledAt asc nulls last, p.id asc");

        TypedQuery<PublicationEntity> query = entityManager.createQuery(jpql.toString(), PublicationEntity.class);
        params.forEach(query::setParameter);
        query.setMaxResults(limit);
        return query.getResultList().stream().map(PublicationRepositoryAdapter::toDomain).toList();
    }

    @Override
    @Transactional
    public List<Publication> findScheduledBySeries(UUID ownerId, String seriesSlug, Instant from, Instant to) {
        StringBuilder jpql = new StringBuilder("""
                select p from PublicationEntity p
                join PostEntity post on post.id = p.postId
                join SeriesEntity series on series.id = post.seriesId
                where series.slug = :seriesSlug
                  and series.ownerUserId = :owner
                  and p.ownerUserId = :owner
                  and p.status <> :cancelled
                  and p.scheduledAt is not null
                """);
        Map<String, Object> params = new HashMap<>();
        params.put("seriesSlug", seriesSlug);
        params.put("owner", ownerId);
        params.put("cancelled", PublicationStatus.CANCELLED);
        if (from != null) {
            jpql.append(" and p.scheduledAt >= :from");
            params.put("from", from);
        }
        if (to != null) {
            jpql.append(" and p.scheduledAt <= :to");
            params.put("to", to);
        }
        jpql.append(" order by p.scheduledAt asc, p.id asc");

        TypedQuery<PublicationEntity> query = entityManager.createQuery(jpql.toString(), PublicationEntity.class);
        params.forEach(query::setParameter);
        return query.getResultList().stream().map(PublicationRepositoryAdapter::toDomain).toList();
    }

    @Override
    @Transactional
    public List<Publication> findByAccountsBetween(UUID ownerId, Collection<UUID> accountIds, Instant from,
            Instant to) {
        return publications.list("ownerUserId = ?1 and accountId in ?2 and scheduledAt >= ?3 and scheduledAt <= ?4",
                ownerId, accountIds, from, to).stream().map(PublicationRepositoryAdapter::toDomain).toList();
    }

    @Override
    @Transactional
    public List<Publication> findPublishedBySeries(UUID ownerId, String seriesSlug) {
        TypedQuery<PublicationEntity> query = entityManager.createQuery("""
                select p from PublicationEntity p
                join PostEntity post on post.id = p.postId
                join SeriesEntity series on series.id = post.seriesId
                where series.slug = :seriesSlug
                  and series.ownerUserId = :owner
                  and p.ownerUserId = :owner
                  and p.status = :published
                order by post.ordinal asc, p.publishedAt asc nulls last, p.id asc
                """, PublicationEntity.class);
        query.setParameter("seriesSlug", seriesSlug);
        query.setParameter("owner", ownerId);
        query.setParameter("published", PublicationStatus.PUBLISHED);
        return query.getResultList().stream().map(PublicationRepositoryAdapter::toDomain).toList();
    }

    @AcrossOwners
    @Override
    @Transactional
    public List<Publication> findPublishedDueForCheckpointAcrossOwners(int checkpointHours, Instant cutoff, int limit) {
        TypedQuery<PublicationEntity> query = entityManager.createQuery("""
                select p from PublicationEntity p
                where p.status = :published
                  and p.publishedAt is not null
                  and p.publishedAt <= :cutoff
                  and not exists (
                      select 1 from MetricSnapshotEntity m
                      where m.publicationId = p.id
                        and m.hoursAfterPublish = :checkpointHours
                        and m.source <> :manual
                  )
                  and p.ownerUserId in (select u.id from AppUserEntity u where u.status = :active)
                order by row_number() over (partition by p.ownerUserId order by p.publishedAt, p.id),
                         p.publishedAt, p.id
                """, PublicationEntity.class);
        query.setParameter("published", PublicationStatus.PUBLISHED);
        query.setParameter("cutoff", cutoff);
        query.setParameter("checkpointHours", checkpointHours);
        query.setParameter("manual", MetricSource.MANUAL);
        query.setParameter("active", UserStatus.ACTIVE.name());
        query.setMaxResults(limit);
        return query.getResultList().stream().map(PublicationRepositoryAdapter::toDomain).toList();
    }

    @Override
    @Transactional
    public EnumMap<PublicationStatus, Long> countByStatus(UUID ownerId) {
        TypedQuery<Object[]> query = entityManager.createQuery(
                "select p.status, count(p) from PublicationEntity p where p.ownerUserId = :owner group by p.status",
                Object[].class);
        query.setParameter("owner", ownerId);
        EnumMap<PublicationStatus, Long> counts = new EnumMap<>(PublicationStatus.class);
        for (PublicationStatus status : PublicationStatus.values()) {
            counts.put(status, 0L);
        }
        for (Object[] row : query.getResultList()) {
            counts.put((PublicationStatus) row[0], (Long) row[1]);
        }
        return counts;
    }

    @Override
    @Transactional
    public List<Publication> findRecentlyPublished(UUID ownerId, int limit) {
        TypedQuery<PublicationEntity> query = entityManager.createQuery("""
                select p from PublicationEntity p
                where p.ownerUserId = :owner
                  and p.status = :status
                  and p.publishedAt is not null
                order by p.publishedAt desc, p.id asc
                """, PublicationEntity.class);
        query.setParameter("owner", ownerId);
        query.setParameter("status", PublicationStatus.PUBLISHED);
        query.setMaxResults(limit);
        return query.getResultList().stream().map(PublicationRepositoryAdapter::toDomain).toList();
    }

    @Override
    @Transactional
    public List<Publication> findNextScheduled(UUID ownerId, Instant from, int limit) {
        TypedQuery<PublicationEntity> query = entityManager.createQuery("""
                select p from PublicationEntity p
                where p.ownerUserId = :owner
                  and p.status = :status
                  and p.scheduledAt is not null
                  and p.scheduledAt >= :from
                order by p.scheduledAt asc, p.id asc
                """, PublicationEntity.class);
        query.setParameter("owner", ownerId);
        query.setParameter("status", PublicationStatus.SCHEDULED);
        query.setParameter("from", from);
        query.setMaxResults(limit);
        return query.getResultList().stream().map(PublicationRepositoryAdapter::toDomain).toList();
    }

    @Override
    @Transactional
    public BigDecimal sumEstimatedCostUsdForNetworkMonth(UUID ownerId, Network network, Instant monthStart, Instant monthEnd,
            UUID excludePublicationId) {
        StringBuilder jpql = new StringBuilder("""
                select coalesce(sum(p.estimatedCostUsd), 0) from PublicationEntity p
                where p.network = :network
                  and p.ownerUserId = :owner
                  and p.status <> :cancelled
                  and p.createdAt >= :from
                  and p.createdAt < :to
                """);
        if (excludePublicationId != null) {
            jpql.append(" and p.id <> :excludeId");
        }
        TypedQuery<BigDecimal> query = entityManager.createQuery(jpql.toString(), BigDecimal.class);
        query.setParameter("network", network);
        query.setParameter("owner", ownerId);
        query.setParameter("cancelled", PublicationStatus.CANCELLED);
        query.setParameter("from", monthStart);
        query.setParameter("to", monthEnd);
        if (excludePublicationId != null) {
            query.setParameter("excludeId", excludePublicationId);
        }
        return query.getSingleResult();
    }

    @AcrossOwners
    @Override
    @Transactional
    public int holdDueAcrossOwners(Instant now, String reason) {
        return publications.update("status = ?1, approvedAt = null, failureReason = ?2, updatedAt = ?3,"
                + " version = version + 1 where status in (?4, ?1) and scheduledAt <= ?3",
                PublicationStatus.SCHEDULED, reason, now, PublicationStatus.APPROVED);
    }

    private static void copy(Publication publication, PublicationEntity entity) {
        entity.postId = publication.postId();
        entity.accountId = publication.accountId();
        entity.network = publication.network();
        entity.format = publication.format();
        entity.status = publication.status();
        entity.scheduledAt = publication.scheduledAt();
        entity.approvedAt = publication.approvedAt();
        entity.publishedAt = publication.publishedAt();
        entity.externalId = publication.externalId();
        entity.permalink = publication.permalink();
        entity.failureReason = publication.failureReason();
        entity.aiGenerated = publication.aiGenerated();
        entity.madeForKids = publication.madeForKids();
        entity.estimatedCostUsd = publication.estimatedCostUsd();
        entity.updatedAt = publication.updatedAt();
        entity.compositionRevision = publication.compositionRevision();
        entity.customized = publication.customized();
        copyItems(publication, entity);
    }

    private static void copyItems(Publication publication, PublicationEntity entity) {
        Map<UUID, PublicationItem> wanted = publication.items().stream()
                .collect(Collectors.toMap(PublicationItem::id, Function.identity()));
        entity.items.removeIf(existing -> !wanted.containsKey(existing.id));
        Map<UUID, PublicationItemEntity> kept = entity.items.stream()
                .collect(Collectors.toMap(existing -> existing.id, Function.identity()));
        for (PublicationItem item : publication.items()) {
            PublicationItemEntity itemEntity = kept.get(item.id());
            if (itemEntity == null) {
                itemEntity = new PublicationItemEntity();
                itemEntity.id = item.id();
                itemEntity.publication = entity;
                entity.items.add(itemEntity);
            }
            itemEntity.position = item.position();
            itemEntity.title = item.title();
            itemEntity.text = item.text();
            itemEntity.altText = item.altText();
            itemEntity.media.clear();
            for (PublicationItemMedia media : item.media()) {
                PublicationItemMediaEmbeddable embeddable = new PublicationItemMediaEmbeddable();
                embeddable.mediaAssetId = media.mediaAssetId();
                embeddable.position = media.position();
                embeddable.role = media.role();
                embeddable.altText = media.altText();
                itemEntity.media.add(embeddable);
            }
        }
    }

    private static Publication toDomain(PublicationEntity entity) {
        List<PublicationItem> items = entity.items.stream()
                .sorted(Comparator.comparingInt((PublicationItemEntity item) -> item.position))
                .map(item -> {
                    List<PublicationItemMedia> media = item.media.stream()
                            .sorted(Comparator.comparingInt(m -> m.position))
                            .map(m -> new PublicationItemMedia(m.mediaAssetId, m.position, m.role, m.altText))
                            .toList();
                    return new PublicationItem(item.id, item.position, item.title, item.text, media,
                            item.altText);
                }).toList();
        return new Publication(entity.id, entity.ownerUserId, entity.postId, entity.accountId, entity.network, entity.format,
                entity.status, entity.scheduledAt, entity.approvedAt, entity.publishedAt, entity.externalId,
                entity.permalink, entity.failureReason, entity.aiGenerated, entity.madeForKids, entity.estimatedCostUsd,
                items, entity.version, entity.createdAt, entity.updatedAt, entity.compositionRevision,
                entity.customized);
    }
}
