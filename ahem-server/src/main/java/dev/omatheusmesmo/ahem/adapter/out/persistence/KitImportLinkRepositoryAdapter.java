package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.util.Optional;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;

import dev.omatheusmesmo.ahem.application.port.KitImportLinkRepository;
import dev.omatheusmesmo.ahem.domain.KitImportLink;

@ApplicationScoped
class KitImportLinkRepositoryAdapter implements KitImportLinkRepository {

    private static final String OWNED_SERIES = "seriesId in (select s.id from SeriesEntity s where s.ownerUserId = ?2)";

    private final PanacheKitImportLinkRepository links;

    KitImportLinkRepositoryAdapter(PanacheKitImportLinkRepository links) {
        this.links = links;
    }

    @Override
    @Transactional
    public KitImportLink save(UUID ownerId, KitImportLink link) {
        if (links.getEntityManager()
                .createQuery("select count(s) from SeriesEntity s where s.id = :id and s.ownerUserId = :owner",
                        Long.class)
                .setParameter("id", link.seriesId())
                .setParameter("owner", ownerId)
                .getSingleResult() == 0) {
            throw new IllegalStateException("Series " + link.seriesId() + " belongs to another user");
        }
        KitImportLinkEntity entity = links.findById(link.id());
        if (entity == null) {
            entity = new KitImportLinkEntity();
            entity.id = link.id();
        }
        entity.seriesId = link.seriesId();
        entity.postKitFolder = link.postKitFolder();
        entity.publicationKitFolder = link.publicationKitFolder();
        entity.postId = link.postId();
        entity.publicationId = link.publicationId();
        links.persist(entity);
        return link;
    }

    @Override
    @Transactional
    public Optional<KitImportLink> find(UUID ownerId, UUID seriesId, String postKitFolder, String publicationKitFolder) {
        return links.find(
                "seriesId = ?1 and postKitFolder = ?3 and publicationKitFolder = ?4 and " + OWNED_SERIES,
                seriesId,
                ownerId,
                postKitFolder,
                publicationKitFolder)
                .firstResultOptional()
                .map(KitImportLinkRepositoryAdapter::toDomain);
    }

    @Override
    @Transactional
    public Optional<UUID> findPostIdByKitFolder(UUID ownerId, UUID seriesId, String postKitFolder) {
        return links.find("seriesId = ?1 and postKitFolder = ?3 and " + OWNED_SERIES, seriesId, ownerId,
                postKitFolder)
                .firstResultOptional()
                .map(entity -> entity.postId);
    }

    private static KitImportLink toDomain(KitImportLinkEntity entity) {
        return new KitImportLink(
                entity.id,
                entity.seriesId,
                entity.postKitFolder,
                entity.publicationKitFolder,
                entity.postId,
                entity.publicationId);
    }
}
