package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;

import dev.omatheusmesmo.ahem.application.port.MediaVariantRepository;
import dev.omatheusmesmo.ahem.application.tenancy.AcrossOwners;
import dev.omatheusmesmo.ahem.domain.MediaVariant;

@ApplicationScoped
class MediaVariantRepositoryAdapter implements MediaVariantRepository {

    private final PanacheMediaVariantRepository variants;
    private final MediaReferenceGuard guard;

    MediaVariantRepositoryAdapter(PanacheMediaVariantRepository variants, MediaReferenceGuard guard) {
        this.guard = guard;
        this.variants = variants;
    }

    @Override
    @Transactional
    public MediaVariant save(UUID ownerId, MediaVariant variant) {
        if (!ownsAsset(ownerId, variant.assetId())) {
            throw new IllegalStateException("Media asset " + variant.assetId() + " belongs to another user");
        }
        guard.lockAvailable(List.of(variant.assetId()));
        MediaVariantEntityId id = new MediaVariantEntityId(variant.assetId(), variant.name());
        MediaVariantEntity entity = variants.findById(id);
        if (entity == null) {
            entity = new MediaVariantEntity();
            entity.id = id;
        }
        entity.sha256 = variant.sha256();
        entity.sizeBytes = variant.sizeBytes();
        entity.storagePath = variant.storagePath();
        variants.persist(entity);
        return toDomain(entity);
    }

    @Override
    @Transactional
    public Optional<MediaVariant> findByAssetIdAndName(UUID ownerId, UUID assetId, String name) {
        if (!ownsAsset(ownerId, assetId)) {
            return Optional.empty();
        }
        return variants.findByIdOptional(new MediaVariantEntityId(assetId, name))
                .map(MediaVariantRepositoryAdapter::toDomain);
    }

    @Override
    @Transactional
    public List<MediaVariant> findByAssetId(UUID ownerId, UUID assetId) {
        if (!ownsAsset(ownerId, assetId)) {
            return List.of();
        }
        return variants.find("id.assetId", assetId).list().stream()
                .map(MediaVariantRepositoryAdapter::toDomain)
                .toList();
    }

    @AcrossOwners
    @Override
    @Transactional
    public boolean existsByStoragePathAcrossOwners(String storagePath) {
        return variants.count("storagePath", storagePath) > 0;
    }

    @Override
    @Transactional
    public boolean deleteByAssetIdAndName(UUID ownerId, UUID assetId, String name) {
        return ownsAsset(ownerId, assetId)
                && variants.delete("id.assetId = ?1 and id.variantName = ?2", assetId, name) > 0;
    }

    @Override
    @Transactional
    public void deleteByAssetId(UUID ownerId, UUID assetId) {
        if (ownsAsset(ownerId, assetId)) {
            variants.delete("id.assetId", assetId);
        }
    }

    private boolean ownsAsset(UUID ownerId, UUID assetId) {
        return variants.getEntityManager()
                .createQuery("select count(a) from MediaAssetEntity a where a.id = :id and a.ownerUserId = :owner",
                        Long.class)
                .setParameter("id", assetId)
                .setParameter("owner", ownerId)
                .getSingleResult() > 0;
    }

    private static MediaVariant toDomain(MediaVariantEntity entity) {
        return new MediaVariant(entity.id.assetId, entity.id.variantName, entity.sha256, entity.sizeBytes,
                entity.storagePath);
    }
}
