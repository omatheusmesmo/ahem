package dev.omatheusmesmo.ahem.application.media;

import jakarta.enterprise.context.ApplicationScoped;

import dev.omatheusmesmo.ahem.application.logging.LogFields;
import io.quarkus.scheduler.Scheduled;
import io.quarkus.scheduler.Scheduled.ConcurrentExecution;
import io.smallrye.common.annotation.RunOnVirtualThread;

@ApplicationScoped
public class StorageWatchJob {

    private final StorageService storage;

    public StorageWatchJob(StorageService storage) {
        this.storage = storage;
    }

    @Scheduled(every = "{ahem.media.space-check-interval}", concurrentExecution = ConcurrentExecution.SKIP, skipExecutionIf = Scheduled.ApplicationNotRunning.class)
    @RunOnVirtualThread
    void run() {
        LogFields.job("storage-watch").run(storage::checkFreeSpace);
    }
}
