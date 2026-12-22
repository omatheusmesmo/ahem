package dev.omatheusmesmo.ahem.application.port;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import dev.omatheusmesmo.ahem.domain.MediaVariant;

public interface MediaVariantRepository {

    MediaVariant save(UUID ownerId, MediaVariant variant);

    Optional<MediaVariant> findByAssetIdAndName(UUID ownerId, UUID assetId, String name);

    List<MediaVariant> findByAssetId(UUID ownerId, UUID assetId);

    /** Whether any row still points at this file, whoever owns it: such a file must stay. */
    boolean existsByStoragePathAcrossOwners(String storagePath);

    boolean deleteByAssetIdAndName(UUID ownerId, UUID assetId, String name);

    void deleteByAssetId(UUID ownerId, UUID assetId);
}
