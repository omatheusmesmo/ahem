package dev.omatheusmesmo.ahem.application.publishing;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;

import org.jboss.logging.Logger;
import org.jboss.logging.Logger.Level;

import dev.omatheusmesmo.ahem.application.logging.LogField;
import dev.omatheusmesmo.ahem.application.logging.LogFields;
import dev.omatheusmesmo.ahem.application.media.MediaOwnerDirectoryMigration;
import dev.omatheusmesmo.ahem.application.port.PublicationClaimRepository;
import dev.omatheusmesmo.ahem.domain.Network;
import io.quarkus.runtime.ShutdownEvent;
import io.quarkus.scheduler.Scheduled;
import io.quarkus.scheduler.Scheduled.ConcurrentExecution;
import io.smallrye.common.annotation.RunOnVirtualThread;

/**
 * Periodically claims due publications via {@code FOR UPDATE SKIP LOCKED} and runs each claimed
 * publication on its own virtual thread, serializing work within each account.
 */
@ApplicationScoped
public class PublicationDispatcher {

    private static final Logger LOG = Logger.getLogger(PublicationDispatcher.class);

    private final PublicationClaimRepository claimRepository;
    private final PublicationStepExecutor executor;
    private final SchedulerConfig schedulerConfig;
    private final ApprovalConfig approvalConfig;
    private final ResilienceConfig resilienceConfig;
    private final DispatcherHeartbeat heartbeat;
    private final Clock clock;
    private final String defaultWorkerId;
    private final AtomicBoolean shuttingDown = new AtomicBoolean(false);
    private final AtomicInteger activePublications = new AtomicInteger(0);
    private final AtomicInteger dispatchesInProgress = new AtomicInteger(0);
    private final Map<UUID, String> heldLeases = new ConcurrentHashMap<>();

    private final MediaOwnerDirectoryMigration mediaMigration;

    public PublicationDispatcher(PublicationClaimRepository claimRepository, PublicationStepExecutor executor,
            SchedulerConfig schedulerConfig, ApprovalConfig approvalConfig, ResilienceConfig resilienceConfig,
            DispatcherHeartbeat heartbeat, Clock clock, MediaOwnerDirectoryMigration mediaMigration) {
        this.mediaMigration = mediaMigration;
        this.claimRepository = claimRepository;
        this.executor = executor;
        this.schedulerConfig = schedulerConfig;
        this.approvalConfig = approvalConfig;
        this.resilienceConfig = resilienceConfig;
        this.heartbeat = heartbeat;
        this.clock = clock;
        this.defaultWorkerId = "ahem-" + UUID.randomUUID();
    }

    @Scheduled(every = "{ahem.scheduler.poll-interval}", concurrentExecution = ConcurrentExecution.SKIP, skipExecutionIf = Scheduled.ApplicationNotRunning.class)
    @RunOnVirtualThread
    void poll() {
        if (shuttingDown.get()) {
            return;
        }
        dispatchDue();
        heartbeat.recordPoll();
    }

    void onShutdown(@Observes ShutdownEvent event) {
        beginShutdown();
        awaitDrain(resilienceConfig.shutdownTimeout());
        releaseRemainingLeases();
    }

    public void beginShutdown() {
        if (shuttingDown.compareAndSet(false, true)) {
            LOG.info("Dispatcher entering graceful shutdown; no new publications will be claimed");
        }
    }

    public void resumeDispatching() {
        shuttingDown.set(false);
    }

    public boolean isShuttingDown() {
        return shuttingDown.get();
    }

    public int activeCount() {
        return activePublications.get();
    }

    public int dispatchDue() {
        return dispatchDue(defaultWorkerId);
    }

    public int dispatchDue(String workerId) {
        dispatchesInProgress.incrementAndGet();
        try {
            LogFields run = LogFields.job("publishing").and(LogField.WORKER_ID, workerId);
            return run.call(() -> claimAndRun(workerId, run));
        } finally {
            dispatchesInProgress.decrementAndGet();
        }
    }

    private int claimAndRun(String workerId, LogFields run) {
        if (shuttingDown.get() || !mediaMigration.isFinished()) {
            return 0;
        }
        Instant now = clock.instant();
        Instant leaseUntil = now.plus(schedulerConfig.leaseDuration());
        boolean includeScheduledWithoutApproval = !approvalConfig.required();
        List<UUID> claimed = claimRepository.claimDuePublicationsAcrossOwners(now, includeScheduledWithoutApproval, workerId,
                leaseUntil, schedulerConfig.batchSize());
        LogFields.event("scheduler.poll")
                .and(LogField.CLAIMED, claimed.size())
                .log(LOG, Level.DEBUG, "scheduler poll");
        if (claimed.isEmpty()) {
            return 0;
        }
        claimed.forEach(publicationId -> heldLeases.put(publicationId, workerId));
        if (shuttingDown.get()) {
            claimed.forEach(publicationId -> releaseHeldLease(publicationId, workerId));
            return 0;
        }
        if (claimed.size() == 1) {
            runOne(claimed.getFirst(), workerId, run);
            return 1;
        }
        List<Throwable> errors = new ArrayList<>();
        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<?>> futures = new ArrayList<>(claimed.size());
            for (UUID publicationId : claimed) {
                futures.add(pool.submit(() -> runOne(publicationId, workerId, run)));
            }
            for (Future<?> future : futures) {
                try {
                    future.get();
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException failure) {
                    errors.add(failure.getCause());
                }
            }
        }
        if (!errors.isEmpty()) {
            Throwable first = errors.getFirst();
            if (first instanceof Error err) {
                throw err;
            }
            if (first instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw new IllegalStateException("Publication execution failed", first);
        }
        return claimed.size();
    }

    /**
     * Sets the fields of the run again, because a thread of the pool does not have them.
     */
    private void runOne(UUID publicationId, String workerId, LogFields run) {
        LogFields.of(LogField.PUBLICATION_ID, publicationId).and(run)
                .run(() -> runClaimed(publicationId, workerId));
    }

    private void runClaimed(UUID publicationId, String workerId) {
        activePublications.incrementAndGet();
        try {
            LogFields.event("publication.claimed").log(LOG, Level.INFO, "publication claimed");
            executor.execute(publicationId, workerId, shuttingDown::get);
        } catch (Error crash) {
            LogFields.event("publication.run_failed").log(LOG, Level.ERROR, "publication run failed", crash);
            throw crash;
        } catch (RuntimeException failure) {
            LogFields.event("publication.run_failed").log(LOG, Level.WARN, "publication run failed", failure);
        } finally {
            heldLeases.remove(publicationId, workerId);
            activePublications.decrementAndGet();
        }
    }

    private void awaitDrain(Duration timeout) {
        long deadlineNanos = System.nanoTime() + Math.max(0L, timeout.toNanos());
        while (dispatchesInProgress.get() > 0 && System.nanoTime() < deadlineNanos) {
            try {
                Thread.sleep(50L);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                break;
            }
        }
    }

    private void releaseRemainingLeases() {
        Map.copyOf(heldLeases).forEach(this::releaseHeldLease);
    }

    private void releaseHeldLease(UUID publicationId, String workerId) {
        try {
            claimRepository.releaseLease(publicationId, workerId);
            heldLeases.remove(publicationId, workerId);
            LogFields.event("publication.released")
                    .and(LogField.PUBLICATION_ID, publicationId)
                    .and(LogField.REASON, "shutdown")
                    .log(LOG, Level.INFO, "publication released");
        } catch (RuntimeException failure) {
            LogFields.event("publication.release_failed")
                    .and(LogField.PUBLICATION_ID, publicationId)
                    .log(LOG, Level.WARN, "publication not released", failure);
        }
    }

    public boolean allowsUnapprovedExecution(Network network) {
        return !approvalConfig.required() && network != Network.LINKEDIN && network != Network.INSTAGRAM;
    }
}
