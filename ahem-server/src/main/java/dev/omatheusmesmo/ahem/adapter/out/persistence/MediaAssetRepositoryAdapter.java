package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.LockModeType;
import jakarta.transaction.Transactional;
import jakarta.transaction.Transactional.TxType;

import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.application.port.MediaAssetRepository;
import dev.omatheusmesmo.ahem.application.port.MediaUsageRepository;
import dev.omatheusmesmo.ahem.application.tenancy.AcrossOwners;
import dev.omatheusmesmo.ahem.domain.MediaAsset;
import io.quarkus.panache.common.Page;
import io.quarkus.panache.common.Sort;

@ApplicationScoped
class MediaAssetRepositoryAdapter implements MediaAssetRepository, MediaUsageRepository {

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
            entity.ownerUserId = asset.ownerId();
            entity.createdAt = asset.createdAt();
            entity.lastUploadedAt = asset.createdAt();
        } else if (!entity.ownerUserId.equals(asset.ownerId())) {
            throw new IllegalStateException("Media asset " + asset.id() + " belongs to another user");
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
    public List<MediaAsset> list(UUID ownerId, PageRequest page) {
        return assets.find("ownerUserId", Sort.by("createdAt", Sort.Direction.Descending), ownerId)
                .page(Page.of(page.page(), page.size()))
                .stream()
                .map(MediaAssetRepositoryAdapter::toDomain)
                .toList();
    }

    @Override
    @Transactional
    public List<MediaAsset> listAvailable(UUID ownerId, PageRequest page) {
        return assets.find("ownerUserId = ?1 and purgedAt is null", Sort.by("createdAt", Sort.Direction.Descending), ownerId)
                .page(Page.of(page.page(), page.size()))
                .stream()
                .map(MediaAssetRepositoryAdapter::toDomain)
                .toList();
    }

    @Override
    @Transactional
    public Optional<MediaAsset> findById(UUID ownerId, UUID id) {
        return assets.find("id = ?1 and ownerUserId = ?2", id, ownerId).firstResultOptional()
                .map(MediaAssetRepositoryAdapter::toDomain);
    }

    @Override
    @Transactional
    public Optional<MediaAsset> findBySha256(UUID ownerId, String sha256) {
        return assets.find("ownerUserId = ?1 and sha256 = ?2", ownerId, sha256).firstResultOptional()
                .map(MediaAssetRepositoryAdapter::toDomain);
    }

    @Override
    @Transactional(TxType.MANDATORY)
    public Optional<MediaAsset> lockById(UUID ownerId, UUID id) {
        return assets.find("id = ?1 and ownerUserId = ?2", id, ownerId)
                .withLock(LockModeType.PESSIMISTIC_WRITE)
                .firstResultOptional()
                .map(entity -> {
                    assets.getEntityManager().refresh(entity);
                    return toDomain(entity);
                });
    }

    @Override
    @Transactional(TxType.MANDATORY)
    public MediaAsset markUploaded(UUID ownerId, UUID id, String storagePath, Instant now) {
        MediaAssetEntity entity = assets.find("id = ?1 and ownerUserId = ?2", id, ownerId).firstResult();
        entity.storagePath = storagePath;
        entity.lastUploadedAt = now;
        entity.purgedAt = null;
        return toDomain(entity);
    }

    @AcrossOwners
    @Override
    @Transactional
    public boolean existsByStoragePathAcrossOwners(String storagePath) {
        return assets.count("storagePath = ?1 and purgedAt is null", storagePath) > 0;
    }

    @Override
    @Transactional
    public boolean isReferencedByNonTerminalPublication(UUID ownerId, UUID mediaAssetId) {
        Object result = assets.getEntityManager().createNativeQuery("""
                select exists (
                    select 1
                    from publication_item_media pim
                    join publication_item pi on pi.id = pim.item_id
                    join publication p on p.id = pi.publication_id
                    where pim.media_asset_id = :assetId
                      and p.owner_user_id = :ownerId
                      and p.status not in ('PUBLISHED', 'CANCELLED')
                )
                """)
                .setParameter("assetId", mediaAssetId)
                .setParameter("ownerId", ownerId)
                .getSingleResult();
        return Boolean.TRUE.equals(result);
    }

    @Override
    @Transactional
    public boolean deleteById(UUID ownerId, UUID id) {
        if (assets.count("id = ?1 and ownerUserId = ?2", id, ownerId) == 0) {
            return false;
        }
        return assets.deleteById(id);
    }

    @AcrossOwners
    @Override
    @Transactional
    public long storedBytesAcrossOwners() {
        Object result = assets.getEntityManager().createNativeQuery("""
                select cast(coalesce(sum(size_bytes), 0) as bigint)
                from (
                    select max(size_bytes) as size_bytes
                    from (
                        select storage_path, size_bytes from media_asset where purged_at is null
                        union all
                        select storage_path, size_bytes from media_variant
                    ) stored
                    group by storage_path
                ) files
                """, Long.class)
                .getSingleResult();
        return ((Number) result).longValue();
    }

    private static MediaAsset toDomain(MediaAssetEntity entity) {
        return new MediaAsset(
                entity.id,
                entity.ownerUserId,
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
                entity.audioChannels,
                entity.purgedAt);
    }
}
