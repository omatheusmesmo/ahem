package dev.omatheusmesmo.ahem.application.publishing;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import jakarta.enterprise.context.ApplicationScoped;

import org.jboss.logging.Logger;

import dev.omatheusmesmo.ahem.application.port.PublicationClaimRepository;
import dev.omatheusmesmo.ahem.domain.Network;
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
    private final Clock clock;
    private final String defaultWorkerId;

    public PublicationDispatcher(PublicationClaimRepository claimRepository, PublicationStepExecutor executor,
            SchedulerConfig schedulerConfig, ApprovalConfig approvalConfig, Clock clock) {
        this.claimRepository = claimRepository;
        this.executor = executor;
        this.schedulerConfig = schedulerConfig;
        this.approvalConfig = approvalConfig;
        this.clock = clock;
        this.defaultWorkerId = "ahem-" + UUID.randomUUID();
    }

    @Scheduled(every = "{ahem.scheduler.poll-interval}", concurrentExecution = ConcurrentExecution.SKIP, skipExecutionIf = Scheduled.ApplicationNotRunning.class)
    @RunOnVirtualThread
    void poll() {
        dispatchDue();
    }

    public int dispatchDue() {
        return dispatchDue(defaultWorkerId);
    }

    public int dispatchDue(String workerId) {
        Instant now = clock.instant();
        Instant leaseUntil = now.plus(schedulerConfig.leaseDuration());
        boolean includeScheduledWithoutApproval = !approvalConfig.required();
        List<UUID> claimed = claimRepository.claimDuePublications(now, includeScheduledWithoutApproval, workerId,
                leaseUntil, schedulerConfig.batchSize());
        if (claimed.isEmpty()) {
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
        try {
            executor.execute(publicationId, workerId);
        } catch (Error crash) {
            LOG.errorf(crash, "Simulated crash or fatal JVM error on publication %s", publicationId);
            throw crash;
        } catch (RuntimeException failure) {
            LOG.warnf(failure, "Failed processing publication %s", publicationId);
        }
    }

    public boolean allowsUnapprovedExecution(Network network) {
        return !approvalConfig.required() && network != Network.LINKEDIN && network != Network.INSTAGRAM;
    }
}
