package dev.omatheusmesmo.ahem.application.port;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.domain.MediaAsset;

public interface MediaAssetRepository {

    MediaAsset save(MediaAsset asset);

    List<MediaAsset> list(UUID ownerId, PageRequest page);

    Optional<MediaAsset> findById(UUID ownerId, UUID id);

    Optional<MediaAsset> findBySha256(UUID ownerId, String sha256);

    /** Whether any user still has a row for these bytes: a stored file may be shared and must then stay. */
    boolean existsBySha256AcrossOwners(String sha256);

    boolean isReferencedByNonTerminalPublication(UUID ownerId, UUID mediaAssetId);

    boolean deleteById(UUID ownerId, UUID id);
}
