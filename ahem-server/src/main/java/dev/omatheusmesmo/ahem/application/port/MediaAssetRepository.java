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

    /** Whether any row still points at this file, whoever owns it: such a file must stay. */
    boolean existsByStoragePathAcrossOwners(String storagePath);

    boolean isReferencedByNonTerminalPublication(UUID ownerId, UUID mediaAssetId);

    boolean deleteById(UUID ownerId, UUID id);
}
