package dev.omatheusmesmo.ahem.application.port;

import java.util.Optional;
import java.util.UUID;

import dev.omatheusmesmo.ahem.domain.KitImportLink;

public interface KitImportLinkRepository {

    KitImportLink save(UUID ownerId, KitImportLink link);

    Optional<KitImportLink> find(UUID ownerId, UUID seriesId, String postKitFolder, String publicationKitFolder);

    Optional<UUID> findPostIdByKitFolder(UUID ownerId, UUID seriesId, String postKitFolder);
}
