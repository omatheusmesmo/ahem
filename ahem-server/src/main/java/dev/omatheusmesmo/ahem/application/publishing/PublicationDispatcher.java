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
            return claimAndRun(workerId);
        } finally {
            dispatchesInProgress.decrementAndGet();
        }
    }

    private int claimAndRun(String workerId) {
        if (shuttingDown.get() || !mediaMigration.isFinished()) {
            return 0;
        }
        Instant now = clock.instant();
        Instant leaseUntil = now.plus(schedulerConfig.leaseDuration());
        boolean includeScheduledWithoutApproval = !approvalConfig.required();
        List<UUID> claimed = claimRepository.claimDuePublicationsAcrossOwners(now, includeScheduledWithoutApproval, workerId,
                leaseUntil, schedulerConfig.batchSize());
        if (claimed.isEmpty()) {
            return 0;
        }
        claimed.forEach(publicationId -> heldLeases.put(publicationId, workerId));
        if (shuttingDown.get()) {
            claimed.forEach(publicationId -> releaseHeldLease(publicationId, workerId));
            return 0;
        }
        if (claimed.size() == 1) {
            runOne(claimed.getFirst(), workerId);
            return 1;
        }
        List<Throwable> errors = new ArrayList<>();
        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<?>> futures = new ArrayList<>(claimed.size());
            for (UUID publicationId : claimed) {
                futures.add(pool.submit(() -> runOne(publicationId, workerId)));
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

    private void runOne(UUID publicationId, String workerId) {
        activePublications.incrementAndGet();
        try {
            executor.execute(publicationId, workerId, shuttingDown::get);
        } catch (Error crash) {
            LOG.errorf(crash, "Simulated crash or fatal JVM error on publication %s", publicationId);
            throw crash;
        } catch (RuntimeException failure) {
            LOG.warnf(failure, "Failed processing publication %s", publicationId);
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
            LOG.infof("Released lease for publication %s during graceful shutdown", publicationId);
        } catch (RuntimeException failure) {
            LOG.warnf("Failed releasing lease for publication %s during shutdown: %s", publicationId,
                    failure.getMessage());
        }
    }

    public boolean allowsUnapprovedExecution(Network network) {
        return !approvalConfig.required() && network != Network.LINKEDIN && network != Network.INSTAGRAM;
    }
}
