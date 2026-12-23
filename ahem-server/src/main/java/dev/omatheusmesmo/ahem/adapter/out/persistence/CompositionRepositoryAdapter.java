package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceException;
import jakarta.transaction.Transactional;

import dev.omatheusmesmo.ahem.application.ConcurrentUpdateException;
import dev.omatheusmesmo.ahem.application.port.CompositionRepository;
import dev.omatheusmesmo.ahem.domain.Composition;
import dev.omatheusmesmo.ahem.domain.CompositionTarget;
import dev.omatheusmesmo.ahem.domain.PublicationItem;
import dev.omatheusmesmo.ahem.domain.PublicationItemMedia;

@ApplicationScoped
class CompositionRepositoryAdapter implements CompositionRepository {

    private static final String WHAT = "Composition of post";
    private static final String PRIMARY_KEY = "post_composition_pkey";
    private static final String OWNED_POST = "select count(p) from PostEntity p, SeriesEntity s"
            + " where p.id = :post and s.id = p.seriesId and s.ownerUserId = :owner";

    private final PanacheCompositionRepository compositions;

    private final MediaReferenceGuard media;

    CompositionRepositoryAdapter(PanacheCompositionRepository compositions, MediaReferenceGuard media) {
        this.compositions = compositions;
        this.media = media;
    }

    @Override
    @Transactional
    public Optional<Composition> find(UUID ownerId, UUID postId) {
        if (!owns(ownerId, postId)) {
            return Optional.empty();
        }
        return compositions.findByIdOptional(postId).map(CompositionRepositoryAdapter::toDomain);
    }

    @Override
    @Transactional
    public Optional<Composition> findForUpdate(UUID ownerId, UUID postId) {
        if (!owns(ownerId, postId)) {
            return Optional.empty();
        }
        return compositions.findByIdOptional(postId, LockModeType.PESSIMISTIC_WRITE)
                .map(CompositionRepositoryAdapter::toDomain);
    }

    @Override
    @Transactional
    public Composition save(UUID ownerId, Composition composition, Instant now) {
        if (!owns(ownerId, composition.postId())) {
            throw new IllegalStateException("Post " + composition.postId() + " belongs to another user");
        }
        CompositionEntity entity = compositions.findById(composition.postId(), LockModeType.PESSIMISTIC_WRITE);
        Long stored = entity == null ? null : entity.revision;
        if (composition.revision() == null ? stored != null : !composition.revision().equals(stored)) {
            throw new ConcurrentUpdateException(WHAT, composition.postId());
        }
        media.lockAvailable(composition.mediaIds().toList());
        if (entity == null) {
            entity = new CompositionEntity();
            entity.postId = composition.postId();
            entity.createdAt = now;
        }
        copy(composition, entity);
        entity.revision = stored == null ? 1 : stored + 1;
        entity.updatedAt = now;
        try {
            compositions.persistAndFlush(entity);
        } catch (PersistenceException failure) {
            boolean raced = ConstraintViolations.in(failure)
                    .filter(violation -> PRIMARY_KEY.equals(violation.getConstraintName()))
                    .isPresent();
            if (!raced) {
                throw failure;
            }
            throw new ConcurrentUpdateException(WHAT, composition.postId());
        }
        return toDomain(entity);
    }

    @Override
    @Transactional
    public boolean referencesMedia(UUID ownerId, UUID mediaAssetId) {
        Object result = compositions.getEntityManager().createNativeQuery("""
                select exists (
                    select 1
                    from (
                        select post_id from post_composition_media where media_asset_id = :assetId
                        union all
                        select t.post_id from post_composition_target_media m
                        join post_composition_target t on t.id = m.target_id
                        where m.media_asset_id = :assetId
                        union all
                        select t.post_id from post_composition_target_item_media m
                        join post_composition_target_item i on i.id = m.item_id
                        join post_composition_target t on t.id = i.target_id
                        where m.media_asset_id = :assetId
                    ) referencing
                    join post p on p.id = referencing.post_id
                    join series s on s.id = p.series_id
                    where s.owner_user_id = :ownerId
                )
                """)
                .setParameter("assetId", mediaAssetId)
                .setParameter("ownerId", ownerId)
                .getSingleResult();
        return Boolean.TRUE.equals(result);
    }

    private boolean owns(UUID ownerId, UUID postId) {
        return compositions.getEntityManager().createQuery(OWNED_POST, Long.class)
                .setParameter("post", postId)
                .setParameter("owner", ownerId)
                .getSingleResult() > 0;
    }

    private static void copy(Composition composition, CompositionEntity entity) {
        entity.title = composition.title();
        entity.body = composition.body();
        entity.aiGenerated = composition.aiGenerated();
        entity.media.clear();
        entity.media.addAll(composition.media());
        entity.targets.clear();
        for (int position = 0; position < composition.targets().size(); position++) {
            entity.targets.add(toEntity(entity, position, composition.targets().get(position)));
        }
    }

    private static CompositionTargetEntity toEntity(CompositionEntity composition, int position,
            CompositionTarget target) {
        CompositionTargetEntity entity = new CompositionTargetEntity();
        entity.id = UUID.randomUUID();
        entity.composition = composition;
        entity.position = position;
        entity.accountId = target.accountId();
        entity.format = target.format();
        entity.scheduledAt = target.scheduledAt();
        entity.singlePost = target.singlePost();
        entity.madeForKids = target.madeForKids();
        entity.overrideTitle = target.title();
        entity.overrideText = target.text();
        entity.mediaOverridden = target.media() != null;
        if (target.media() != null) {
            entity.media.addAll(target.media());
        }
        if (target.items() != null) {
            for (PublicationItem item : target.items()) {
                entity.items.add(toEntity(entity, item));
            }
        }
        return entity;
    }

    private static CompositionItemEntity toEntity(CompositionTargetEntity target, PublicationItem item) {
        CompositionItemEntity entity = new CompositionItemEntity();
        entity.id = UUID.randomUUID();
        entity.target = target;
        entity.position = item.position();
        entity.title = item.title();
        entity.text = item.text();
        entity.altText = item.altText();
        for (PublicationItemMedia media : item.media()) {
            PublicationItemMediaEmbeddable embeddable = new PublicationItemMediaEmbeddable();
            embeddable.mediaAssetId = media.mediaAssetId();
            embeddable.position = media.position();
            embeddable.role = media.role();
            embeddable.altText = media.altText();
            entity.media.add(embeddable);
        }
        return entity;
    }

    private static Composition toDomain(CompositionEntity entity) {
        List<CompositionTarget> targets = entity.targets.stream()
                .sorted(Comparator.comparingInt((CompositionTargetEntity target) -> target.position))
                .map(CompositionRepositoryAdapter::toDomain)
                .toList();
        return new Composition(entity.postId, entity.title, entity.body, entity.aiGenerated, entity.media, targets,
                entity.revision);
    }

    private static CompositionTarget toDomain(CompositionTargetEntity entity) {
        List<PublicationItem> items = entity.items.stream()
                .sorted(Comparator.comparingInt((CompositionItemEntity item) -> item.position))
                .map(item -> new PublicationItem(item.id, item.position, item.title, item.text,
                        item.media.stream()
                                .sorted(Comparator.comparingInt(media -> media.position))
                                .map(media -> new PublicationItemMedia(media.mediaAssetId, media.position, media.role,
                                        media.altText))
                                .toList(),
                        item.altText))
                .toList();
        return new CompositionTarget(entity.accountId, entity.format, entity.scheduledAt, entity.singlePost,
                entity.madeForKids, entity.overrideTitle, entity.overrideText,
                entity.mediaOverridden ? entity.media : null, items);
    }
}
