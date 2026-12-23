package dev.omatheusmesmo.ahem.application.security;

import jakarta.enterprise.context.ApplicationScoped;

import io.quarkus.scheduler.Scheduled;
import io.quarkus.scheduler.Scheduled.ConcurrentExecution;
import io.smallrye.common.annotation.RunOnVirtualThread;

/** Finishes deletions that could not be completed in the request that asked for them. */
@ApplicationScoped
public class UserDeletionJob {

    private final UserDeletionService deletions;

    public UserDeletionJob(UserDeletionService deletions) {
        this.deletions = deletions;
    }

    @Scheduled(every = "{ahem.users.deletion-retry-every}", concurrentExecution = ConcurrentExecution.SKIP, skipExecutionIf = Scheduled.ApplicationNotRunning.class)
    @RunOnVirtualThread
    void run() {
        deletions.resumeAll();
    }
}
