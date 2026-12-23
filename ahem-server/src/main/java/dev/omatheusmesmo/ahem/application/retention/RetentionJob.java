package dev.omatheusmesmo.ahem.application.retention;

import jakarta.enterprise.context.ApplicationScoped;

import io.quarkus.scheduler.Scheduled;
import io.quarkus.scheduler.Scheduled.ConcurrentExecution;
import io.smallrye.common.annotation.RunOnVirtualThread;

@ApplicationScoped
public class RetentionJob {

    private final RetentionService retention;
    private final MediaRetentionService media;

    public RetentionJob(RetentionService retention, MediaRetentionService media) {
        this.retention = retention;
        this.media = media;
    }

    @Scheduled(every = "{ahem.retention.interval}", concurrentExecution = ConcurrentExecution.SKIP, skipExecutionIf = Scheduled.ApplicationNotRunning.class)
    @RunOnVirtualThread
    void run() {
        retention.purge();
        media.purge();
    }
}
