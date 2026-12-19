package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;

import dev.omatheusmesmo.ahem.application.port.MediaVariantRepository;
import dev.omatheusmesmo.ahem.domain.MediaVariant;

@ApplicationScoped
class MediaVariantRepositoryAdapter implements MediaVariantRepository {

    private final PanacheMediaVariantRepository variants;

    MediaVariantRepositoryAdapter(PanacheMediaVariantRepository variants) {
        this.variants = variants;
    }

    @Override
    @Transactional
    public MediaVariant save(MediaVariant variant) {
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
    public Optional<MediaVariant> findByAssetIdAndName(UUID assetId, String name) {
        return variants.findByIdOptional(new MediaVariantEntityId(assetId, name))
                .map(MediaVariantRepositoryAdapter::toDomain);
    }

    @Override
    @Transactional
    public List<MediaVariant> findByAssetId(UUID assetId) {
        return variants.find("id.assetId", assetId).list().stream()
                .map(MediaVariantRepositoryAdapter::toDomain)
                .toList();
    }

    @Override
    @Transactional
    public Optional<MediaVariant> findBySha256(String sha256) {
        return variants.find("sha256", sha256).firstResultOptional()
                .map(MediaVariantRepositoryAdapter::toDomain);
    }

    @Override
    @Transactional
    public boolean deleteByAssetIdAndName(UUID assetId, String name) {
        return variants.delete("id.assetId = ?1 and id.variantName = ?2", assetId, name) > 0;
    }

    @Override
    @Transactional
    public void deleteByAssetId(UUID assetId) {
        variants.delete("id.assetId", assetId);
    }

    private static MediaVariant toDomain(MediaVariantEntity entity) {
        return new MediaVariant(entity.id.assetId, entity.id.variantName, entity.sha256, entity.sizeBytes,
                entity.storagePath);
    }
}
