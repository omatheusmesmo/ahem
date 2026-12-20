package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;

import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.application.port.MediaAssetRepository;
import dev.omatheusmesmo.ahem.domain.MediaAsset;
import io.quarkus.panache.common.Page;
import io.quarkus.panache.common.Sort;

@ApplicationScoped
class MediaAssetRepositoryAdapter implements MediaAssetRepository {

    private final PanacheMediaAssetRepository assets;

    MediaAssetRepositoryAdapter(PanacheMediaAssetRepository assets) {
        this.assets = assets;
    }

    @Override
    @Transactional
    public MediaAsset save(MediaAsset asset) {
        MediaAssetEntity entity = assets.findById(asset.id());
        if (entity == null) {
            entity = new MediaAssetEntity();
            entity.id = asset.id();
            entity.createdAt = asset.createdAt();
        }
        entity.sha256 = asset.sha256();
        entity.originalFilename = asset.originalFilename();
        entity.contentType = asset.contentType();
        entity.sizeBytes = asset.sizeBytes();
        entity.width = asset.width();
        entity.height = asset.height();
        entity.durationMs = asset.durationMs();
        entity.videoCodec = asset.videoCodec();
        entity.audioCodec = asset.audioCodec();
        entity.frameRate = asset.frameRate();
        entity.minFrameRate = asset.minFrameRate();
        entity.maxFrameRate = asset.maxFrameRate();
        entity.audioSampleRate = asset.audioSampleRate();
        entity.audioChannels = asset.audioChannels();
        entity.storagePath = asset.storagePath();
        assets.persist(entity);
        return toDomain(entity);
    }

    @Override
    @Transactional
    public List<MediaAsset> list(PageRequest page) {
        return assets.findAll(Sort.by("createdAt", Sort.Direction.Descending)).page(Page.of(page.page(), page.size()))
                .stream()
                .map(MediaAssetRepositoryAdapter::toDomain)
                .toList();
    }

    @Override
    @Transactional
    public Optional<MediaAsset> findById(UUID id) {
        return assets.findByIdOptional(id).map(MediaAssetRepositoryAdapter::toDomain);
    }

    @Override
    @Transactional
    public Optional<MediaAsset> findBySha256(String sha256) {
        return assets.find("sha256", sha256).firstResultOptional().map(MediaAssetRepositoryAdapter::toDomain);
    }

    @Override
    @Transactional
    public boolean isReferencedByNonTerminalPublication(UUID mediaAssetId) {
        Object result = assets.getEntityManager().createNativeQuery("""
                select exists (
                    select 1
                    from publication_item_media pim
                    join publication_item pi on pi.id = pim.item_id
                    join publication p on p.id = pi.publication_id
                    where pim.media_asset_id = :assetId
                      and p.status not in ('PUBLISHED', 'CANCELLED')
                )
                """)
                .setParameter("assetId", mediaAssetId)
                .getSingleResult();
        return Boolean.TRUE.equals(result);
    }

    @Override
    @Transactional
    public boolean deleteById(UUID id) {
        return assets.deleteById(id);
    }

    private static MediaAsset toDomain(MediaAssetEntity entity) {
        return new MediaAsset(
                entity.id,
                entity.sha256,
                entity.originalFilename,
                entity.contentType,
                entity.sizeBytes,
                entity.width,
                entity.height,
                entity.durationMs,
                entity.storagePath,
                entity.createdAt,
                entity.videoCodec,
                entity.audioCodec,
                entity.frameRate,
                entity.minFrameRate,
                entity.maxFrameRate,
                entity.audioSampleRate,
                entity.audioChannels);
    }
}
