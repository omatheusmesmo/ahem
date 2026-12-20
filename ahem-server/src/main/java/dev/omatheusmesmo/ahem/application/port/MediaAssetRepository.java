package dev.omatheusmesmo.ahem.application.port;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.domain.MediaAsset;

public interface MediaAssetRepository {

    MediaAsset save(MediaAsset asset);

    List<MediaAsset> list(PageRequest page);

    Optional<MediaAsset> findById(UUID id);

    Optional<MediaAsset> findBySha256(String sha256);

    boolean isReferencedByNonTerminalPublication(UUID mediaAssetId);

    boolean deleteById(UUID id);
}
