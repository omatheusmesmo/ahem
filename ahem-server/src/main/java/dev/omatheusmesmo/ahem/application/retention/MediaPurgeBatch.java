package dev.omatheusmesmo.ahem.application.retention;

import java.io.UncheckedIOException;
import java.time.Instant;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;
import jakarta.transaction.Transactional.TxType;

import org.jboss.logging.Logger;

import dev.omatheusmesmo.ahem.application.audit.AuditService;
import dev.omatheusmesmo.ahem.application.port.MediaAssetRepository;
import dev.omatheusmesmo.ahem.application.port.MediaPurgeRepository;
import dev.omatheusmesmo.ahem.application.port.MediaPurgeRepository.Purged;
import dev.omatheusmesmo.ahem.application.port.MediaPurgeRepository.QueuedFile;
import dev.omatheusmesmo.ahem.application.port.MediaStore;
import dev.omatheusmesmo.ahem.application.port.MediaVariantRepository;

/**
 * One step of the media cleanup in its own transaction. Purging rows and deleting a file are separate steps: a file
 * only leaves the disk after the purge of its rows was committed, and a stop in between leaves it in the queue.
 */
@ApplicationScoped
public class MediaPurgeBatch {

    private static final Logger LOG = Logger.getLogger(MediaPurgeBatch.class);

    private final MediaPurgeRepository cleanup;
    private final MediaAssetRepository assets;
    private final MediaVariantRepository variants;
    private final MediaStore store;
    private final AuditService audit;

    public MediaPurgeBatch(MediaPurgeRepository cleanup, MediaAssetRepository assets, MediaVariantRepository variants,
            MediaStore store, AuditService audit) {
        this.cleanup = cleanup;
        this.assets = assets;
        this.variants = variants;
        this.store = store;
        this.audit = audit;
    }

    @Transactional(TxType.REQUIRES_NEW)
    public Purged purge(Instant publishedCutoff, Instant unusedCutoff, Instant now, int limit) {
        Purged purged = cleanup.purge(publishedCutoff, unusedCutoff, now, limit);
        if (purged.assets() > 0) {
            audit.recordInCurrentTransaction(RetentionBatch.AUDIT_ACTOR, "system", RetentionBatch.AUDIT_ACTION,
                    "media removed=" + purged.assets() + " files=" + purged.files() + " bytes=" + purged.bytes(), "SUCCESS",
                    null);
        }
        return purged;
    }

    /** A file that a writer holds or that cannot be deleted stays queued for the next run. */
    @Transactional(TxType.REQUIRES_NEW)
    public void delete(QueuedFile file) {
        if (!cleanup.tryReserveForDeletion(file.ownerId())) {
            return;
        }
        if (!assets.existsByStoragePathAcrossOwners(file.storagePath())
                && !variants.existsByStoragePathAcrossOwners(file.storagePath())) {
            try {
                store.delete(file.storagePath());
            } catch (UncheckedIOException failure) {
                LOG.warnf(failure, "Could not delete the purged media file %s", file.storagePath());
                return;
            }
        }
        cleanup.removeFromQueue(file.storagePath());
    }
}
