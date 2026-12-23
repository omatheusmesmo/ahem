package dev.omatheusmesmo.ahem.application.retention;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import jakarta.enterprise.context.ApplicationScoped;

import org.jboss.logging.Logger;

import dev.omatheusmesmo.ahem.application.port.MediaPurgeRepository;
import dev.omatheusmesmo.ahem.application.port.MediaPurgeRepository.Purged;
import dev.omatheusmesmo.ahem.application.port.MediaPurgeRepository.QueuedFile;

/**
 * Removes the bytes of media that no longer has a use, in bounded batches. What a run leaves over is taken by the
 * next one.
 */
@ApplicationScoped
public class MediaRetentionService {

    private static final Logger LOG = Logger.getLogger(MediaRetentionService.class);

    private final MediaPurgeBatch batch;
    private final MediaPurgeRepository cleanup;
    private final RetentionConfig config;
    private final Clock clock;

    public MediaRetentionService(MediaPurgeBatch batch, MediaPurgeRepository cleanup, RetentionConfig config,
            Clock clock) {
        this.batch = batch;
        this.cleanup = cleanup;
        this.config = config;
        this.clock = clock;
    }

    public void purge() {
        try {
            purgeRows(clock.instant());
        } catch (RuntimeException failure) {
            LOG.warn("Cleanup of media failed; the next run tries again", failure);
        }
        deleteQueuedFiles();
    }

    private void purgeRows(Instant now) {
        Instant published = cutoff(now, config.mediaPublished());
        Instant unused = cutoff(now, config.mediaUnused());
        if (Instant.EPOCH.equals(published) && Instant.EPOCH.equals(unused)) {
            return;
        }
        int limit = config.batchSize();
        int assets = 0;
        int files = 0;
        long bytes = 0;
        for (int round = 0; round < RetentionService.MAX_BATCHES_PER_RULE; round++) {
            Purged purged = batch.purge(published, unused, now, limit);
            assets += purged.assets();
            files += purged.files();
            bytes += purged.bytes();
            if (purged.assets() < limit) {
                break;
            }
        }
        if (assets > 0) {
            LOG.infof("Media cleanup removes %d files of %d media assets, %d bytes", files, assets, bytes);
        }
    }

    private void deleteQueuedFiles() {
        int limit = config.batchSize();
        String after = "";
        for (int round = 0; round < RetentionService.MAX_BATCHES_PER_RULE; round++) {
            List<QueuedFile> files = cleanup.queuedAfter(after, limit);
            for (QueuedFile file : files) {
                try {
                    batch.delete(file);
                } catch (RuntimeException failure) {
                    LOG.warnf(failure, "Could not delete the purged media file %s", file.storagePath());
                }
                after = file.storagePath();
            }
            if (files.size() < limit) {
                return;
            }
        }
    }

    private static Instant cutoff(Instant now, Duration retention) {
        return retention.isZero() ? Instant.EPOCH : now.minus(retention);
    }
}
