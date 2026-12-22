package dev.omatheusmesmo.ahem.application.port;

import java.time.Instant;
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

    /** The same page as {@code list}, without the purged rows. */
    List<MediaAsset> listAvailable(UUID ownerId, PageRequest page);

    /** Reads the row and keeps the cleanup and other uploads of the same file away until the transaction ends. */
    Optional<MediaAsset> lockById(UUID ownerId, UUID id);

    /** Records an upload of a file that already has a row, and brings back one that was purged. */
    MediaAsset markUploaded(UUID ownerId, UUID id, String storagePath, Instant now);

    /** Whether any row that is not purged points at this file, whoever owns it: such a file must stay. */
    boolean existsByStoragePathAcrossOwners(String storagePath);

    boolean isReferencedByNonTerminalPublication(UUID ownerId, UUID mediaAssetId);

    boolean deleteById(UUID ownerId, UUID id);
}
