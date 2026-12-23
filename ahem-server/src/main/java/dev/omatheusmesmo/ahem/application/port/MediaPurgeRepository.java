package dev.omatheusmesmo.ahem.application.port;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** The cleanup of media that no longer has a use. */
public interface MediaPurgeRepository {

    /**
     * Keeps the files of this user on disk until the current transaction ends. Whoever writes a file and then the
     * row that points at it calls this first.
     */
    void holdFiles(UUID ownerId);

    /**
     * Marks at most {@code limit} assets as purged, removes their variant rows and queues their files for deletion,
     * all in the current transaction. An asset that something may still send is never taken. A cutoff at the epoch
     * takes nothing under its rule.
     */
    Purged purge(Instant publishedCutoff, Instant unusedCutoff, Instant now, int limit);

    /** Queued files after {@code path}, in path order. */
    List<QueuedFile> queuedAfter(String path, int limit);

    /** Whether no writer holds the files of this user. A success keeps them away until the transaction ends. */
    boolean tryReserveForDeletion(UUID ownerId);

    void removeFromQueue(String storagePath);

    record Purged(int assets, int files, long bytes) {
    }

    record QueuedFile(String storagePath, UUID ownerId) {
    }
}
