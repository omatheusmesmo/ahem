package dev.omatheusmesmo.ahem.application.media;

import java.io.UncheckedIOException;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;

import org.jboss.logging.Logger;

import dev.omatheusmesmo.ahem.application.port.MediaAssetRepository;
import dev.omatheusmesmo.ahem.application.port.MediaRelocationRepository;
import dev.omatheusmesmo.ahem.application.port.MediaRelocationRepository.StoredFile;
import dev.omatheusmesmo.ahem.application.port.MediaStore;
import dev.omatheusmesmo.ahem.application.port.MediaVariantRepository;
import dev.omatheusmesmo.ahem.application.tenancy.AcrossOwners;
import io.quarkus.runtime.StartupEvent;

/**
 * Moves media stored before files belonged to a user into the directory of its owner. For each row the file is
 * copied, the copy is verified, the row is committed, and only then the old file is deleted if no row points at it.
 * Stopping at any point is safe: the next start continues. A file that is missing or does not match its hash is
 * left where it is, with its row. Publishing waits until the task has run.
 */
@ApplicationScoped
public class MediaOwnerDirectoryMigration {

    private static final Logger LOG = Logger.getLogger(MediaOwnerDirectoryMigration.class);
    private static final int BATCH_SIZE = 100;
    private static final UUID FIRST = new UUID(0, 0);

    private final MediaRelocationRepository rows;
    private final MediaAssetRepository assets;
    private final MediaVariantRepository variants;
    private final MediaStore store;
    private final AtomicBoolean finished = new AtomicBoolean();

    public MediaOwnerDirectoryMigration(MediaRelocationRepository rows, MediaAssetRepository assets,
            MediaVariantRepository variants, MediaStore store) {
        this.rows = rows;
        this.assets = assets;
        this.variants = variants;
        this.store = store;
    }

    void onStart(@Observes StartupEvent started) {
        run();
    }

    public boolean isFinished() {
        return finished.get();
    }

    @AcrossOwners
    public void run() {
        moveAssets();
        moveVariants();
        deleteLeftovers();
        finished.set(true);
    }

    private void moveAssets() {
        UUID after = FIRST;
        List<StoredFile> batch;
        do {
            batch = rows.findAssetsOutsideOwnerDirectoryAcrossOwners(after, BATCH_SIZE);
            for (StoredFile file : batch) {
                move(file);
                after = file.assetId();
            }
        } while (batch.size() == BATCH_SIZE);
    }

    private void moveVariants() {
        UUID afterAsset = FIRST;
        String afterVariant = "";
        List<StoredFile> batch;
        do {
            batch = rows.findVariantsOutsideOwnerDirectoryAcrossOwners(afterAsset, afterVariant, BATCH_SIZE);
            for (StoredFile file : batch) {
                move(file);
                afterAsset = file.assetId();
                afterVariant = file.variant();
            }
        } while (batch.size() == BATCH_SIZE);
    }

    private void move(StoredFile file) {
        String source = file.storagePath();
        String target = MediaStore.ownerPath(file.ownerId(), file.sha256());
        try {
            if (!store.copyVerified(source, target, file.sha256())) {
                LOG.warnf("Media file of asset %s is missing or damaged, left at %s", file.assetId(), source);
                return;
            }
            if (rows.relocateAcrossOwners(file, target)) {
                deleteIfUnreferenced(source);
            } else {
                deleteIfUnreferenced(target);
            }
        } catch (UncheckedIOException failure) {
            LOG.warnf(failure, "Could not move the media file of asset %s, left at %s", file.assetId(), source);
        }
    }

    private void deleteIfUnreferenced(String storagePath) {
        if (!assets.existsByStoragePathAcrossOwners(storagePath)
                && !variants.existsByStoragePathAcrossOwners(storagePath)) {
            store.delete(storagePath);
        }
    }

    /**
     * Removes old files whose row was committed but which a stop left behind. Files of no row stay. This is only
     * cleanup: a failure is logged and never stops the server from starting.
     */
    private void deleteLeftovers() {
        List<String> found;
        try {
            found = store.filesOutsideOwnerDirectories();
        } catch (UncheckedIOException failure) {
            LOG.warn("Could not list media files of the old layout", failure);
            return;
        }
        for (String legacy : found) {
            try {
                deleteIfCopied(legacy);
            } catch (UncheckedIOException failure) {
                LOG.warnf(failure, "Could not remove the old media file %s", legacy);
            }
        }
    }

    private void deleteIfCopied(String legacy) {
        if (assets.existsByStoragePathAcrossOwners(legacy) || variants.existsByStoragePathAcrossOwners(legacy)) {
            return;
        }
        String name = legacy.substring(legacy.lastIndexOf('/') + 1);
        int dot = name.indexOf('.');
        String hash = dot < 0 ? name : name.substring(0, dot);
        String suffix = dot < 0 ? "" : name.substring(dot);
        boolean copied = rows.findBySha256AcrossOwners(hash).stream()
                .anyMatch(file -> store.sameContent(legacy, file.storagePath() + suffix));
        if (copied) {
            store.delete(legacy);
        }
    }
}
