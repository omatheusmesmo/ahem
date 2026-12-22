package dev.omatheusmesmo.ahem.application.port;

import java.util.List;
import java.util.UUID;

/**
 * The media rows of every owner, for the startup task that moves files into the directory of their owner. No
 * request reaches this port.
 */
public interface MediaRelocationRepository {

    /** Assets whose file is not under the directory of their owner, by id after {@code afterId}. */
    List<StoredFile> findAssetsOutsideOwnerDirectoryAcrossOwners(UUID afterId, int limit);

    /** Variants whose file is not under the directory of their asset's owner, after the given key. */
    List<StoredFile> findVariantsOutsideOwnerDirectoryAcrossOwners(UUID afterAssetId, String afterVariant, int limit);

    /** Every asset and variant with these bytes. */
    List<StoredFile> findBySha256AcrossOwners(String sha256);

    /** Points the row at its new file. {@code false} when the row is gone. */
    boolean relocateAcrossOwners(StoredFile file, String storagePath);

    /** A media row: {@code variant} is {@code null} for the asset itself. */
    record StoredFile(UUID assetId, String variant, UUID ownerId, String sha256, String storagePath) {
    }
}
