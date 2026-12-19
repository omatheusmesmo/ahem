package dev.omatheusmesmo.ahem.application.port;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import dev.omatheusmesmo.ahem.domain.MediaVariant;

public interface MediaVariantRepository {

    MediaVariant save(MediaVariant variant);

    Optional<MediaVariant> findByAssetIdAndName(UUID assetId, String name);

    List<MediaVariant> findByAssetId(UUID assetId);

    Optional<MediaVariant> findBySha256(String sha256);

    boolean deleteByAssetIdAndName(UUID assetId, String name);

    void deleteByAssetId(UUID assetId);
}
