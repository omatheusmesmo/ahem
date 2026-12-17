package io.github.omatheusmesmo.ahem.adapter.out.persistence;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.OptimisticLockException;
import jakarta.transaction.Transactional;

import io.github.omatheusmesmo.ahem.application.ConcurrentUpdateException;
import io.github.omatheusmesmo.ahem.application.PageRequest;
import io.github.omatheusmesmo.ahem.application.port.PublicationRepository;
import io.github.omatheusmesmo.ahem.domain.Publication;
import io.github.omatheusmesmo.ahem.domain.PublicationItem;
import io.quarkus.panache.common.Page;
import io.quarkus.panache.common.Sort;

@ApplicationScoped
class PublicationRepositoryAdapter implements PublicationRepository {

    private final PanachePublicationRepository publications;

    PublicationRepositoryAdapter(PanachePublicationRepository publications) {
        this.publications = publications;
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
        if (entity == null) {
            entity = new PublicationEntity();
            entity.id = publication.id();
            entity.createdAt = publication.createdAt();
        } else if (publication.version() == null || publication.version() != entity.version) {
            throw new ConcurrentUpdateException("Publication", publication.id());
        }
        copy(publication, entity);
        try {
            publications.persistAndFlush(entity);
        } catch (OptimisticLockException stale) {
            throw new ConcurrentUpdateException("Publication", publication.id());
        }
        return toDomain(entity);
    }

    @Override
    @Transactional
    public Optional<Publication> findById(UUID id) {
        return publications.findByIdOptional(id).map(PublicationRepositoryAdapter::toDomain);
    }

    @Override
    @Transactional
    public List<Publication> findByPost(UUID postId, PageRequest page) {
        return publications.find("postId", Sort.by("createdAt").and("id"), postId)
                .page(Page.of(page.page(), page.size())).stream().map(PublicationRepositoryAdapter::toDomain).toList();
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
        entity.updatedAt = publication.updatedAt();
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
        }
    }

    private static Publication toDomain(PublicationEntity entity) {
        List<PublicationItem> items = entity.items.stream()
                .sorted(Comparator.comparingInt((PublicationItemEntity item) -> item.position))
                .map(item -> new PublicationItem(item.id, item.position, item.title, item.text)).toList();
        return new Publication(entity.id, entity.postId, entity.accountId, entity.network, entity.format,
                entity.status, entity.scheduledAt, entity.approvedAt, entity.publishedAt, entity.externalId,
                entity.permalink, entity.failureReason, entity.aiGenerated, items, entity.version, entity.createdAt,
                entity.updatedAt);
    }
}
