package dev.omatheusmesmo.ahem.application.publishing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.application.media.MediaOwnerDirectoryMigration;
import dev.omatheusmesmo.ahem.application.port.PublicationClaimRepository;

class PublicationDispatcherShutdownTest {

    private final UUID publicationId = UUID.randomUUID();
    private final BlockingClaimRepository claims = new BlockingClaimRepository(publicationId);
    private final PublicationStepExecutor executor = mock(PublicationStepExecutor.class);

    @Test
    void shutdownWaitsForAClaimInProgressAndLeavesNoLease() throws Exception {
        PublicationDispatcher dispatcher = dispatcher(Duration.ofSeconds(10));
        Thread dispatch = Thread.ofPlatform().start(() -> dispatcher.dispatchDue("worker-a"));
        assertTrue(claims.claimEntered.await(5, TimeUnit.SECONDS));

        Thread shutdown = Thread.ofPlatform().start(() -> dispatcher.onShutdown(null));
        awaitReturnOrSleep(shutdown);
        boolean waitedForClaim = shutdown.isAlive();
        claims.allowClaimToCommit.countDown();
        shutdown.join(Duration.ofSeconds(5));
        Map<UUID, String> leasesAtShutdownEnd = Map.copyOf(claims.leases);
        dispatch.join(Duration.ofSeconds(5));

        assertTrue(waitedForClaim, "shutdown returned while a claim was still in progress");
        assertEquals(Map.of(), leasesAtShutdownEnd);
        assertFalse(dispatch.isAlive());
        verifyNoInteractions(executor);
    }

    @Test
    void claimThatCommitsAfterTheDrainBoundIsReleasedAtOnce() throws Exception {
        PublicationDispatcher dispatcher = dispatcher(Duration.ZERO);
        Thread dispatch = Thread.ofPlatform().start(() -> dispatcher.dispatchDue("worker-a"));
        assertTrue(claims.claimEntered.await(5, TimeUnit.SECONDS));

        dispatcher.onShutdown(null);
        claims.allowClaimToCommit.countDown();
        dispatch.join(Duration.ofSeconds(5));

        assertEquals(Map.of(), claims.leases);
        verifyNoInteractions(executor);
    }

    private PublicationDispatcher dispatcher(Duration shutdownTimeout) {
        SchedulerConfig scheduler = mock(SchedulerConfig.class);
        when(scheduler.leaseDuration()).thenReturn(Duration.ofMinutes(2));
        when(scheduler.batchSize()).thenReturn(10);
        ResilienceConfig resilience = mock(ResilienceConfig.class);
        when(resilience.shutdownTimeout()).thenReturn(shutdownTimeout);
        ApprovalConfig approval = mock(ApprovalConfig.class);
        when(approval.required()).thenReturn(true);
        MediaOwnerDirectoryMigration mediaMigration = mock(MediaOwnerDirectoryMigration.class);
        when(mediaMigration.isFinished()).thenReturn(true);
        return new PublicationDispatcher(claims, executor, scheduler, approval, resilience,
                mock(DispatcherHeartbeat.class), Clock.fixed(Instant.parse("2026-12-20T12:00:00Z"), ZoneOffset.UTC),
                mediaMigration);
    }

    private static void awaitReturnOrSleep(Thread thread) throws InterruptedException {
        while (thread.isAlive() && thread.getState() != Thread.State.TIMED_WAITING) {
            Thread.sleep(5L);
        }
    }

    private static final class BlockingClaimRepository implements PublicationClaimRepository {

        private final CountDownLatch claimEntered = new CountDownLatch(1);
        private final CountDownLatch allowClaimToCommit = new CountDownLatch(1);
        private final Map<UUID, String> leases = new ConcurrentHashMap<>();
        private final UUID due;

        private BlockingClaimRepository(UUID due) {
            this.due = due;
        }

        @Override
        public List<UUID> claimDuePublicationsAcrossOwners(Instant now, boolean includeScheduledWithoutApproval,
                String workerId,
                Instant leaseUntil, int limit) {
            claimEntered.countDown();
            try {
                assertTrue(allowClaimToCommit.await(10, TimeUnit.SECONDS));
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
            leases.put(due, workerId);
            return List.of(due);
        }

        @Override
        public void renewLease(UUID publicationId, String workerId, Instant leaseUntil) {
            leases.put(publicationId, workerId);
        }

        @Override
        public void releaseLease(UUID publicationId) {
            leases.remove(publicationId);
        }

        @Override
        public void releaseLease(UUID publicationId, String workerId) {
            leases.remove(publicationId, workerId);
        }

        @Override
        public long countPublishedOnAccountAcrossOwners(UUID accountId, Instant since) {
            return 0;
        }
    }
}
