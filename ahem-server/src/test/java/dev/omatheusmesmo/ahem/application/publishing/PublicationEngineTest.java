package dev.omatheusmesmo.ahem.application.publishing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.application.media.ImageTranscodingUnavailableException;
import dev.omatheusmesmo.ahem.application.port.PublicationClaimRepository;
import dev.omatheusmesmo.ahem.application.port.PublicationRepository;
import dev.omatheusmesmo.ahem.application.port.PublicationStepRepository;
import dev.omatheusmesmo.ahem.application.port.SocialAccountRepository;
import dev.omatheusmesmo.ahem.domain.AccountStatus;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Publication;
import dev.omatheusmesmo.ahem.domain.PublicationFormat;
import dev.omatheusmesmo.ahem.domain.PublicationItem;
import dev.omatheusmesmo.ahem.domain.PublicationStatus;
import dev.omatheusmesmo.ahem.domain.PublicationStep;
import dev.omatheusmesmo.ahem.domain.PublicationStepStatus;
import dev.omatheusmesmo.ahem.domain.SocialAccount;
import dev.omatheusmesmo.ahem.support.FakePublisher;
import dev.omatheusmesmo.ahem.support.FakePublisher.RecordedCall;
import dev.omatheusmesmo.ahem.support.FakePublisher.SimulatedCrashError;
import dev.omatheusmesmo.ahem.support.MutableClock;
import dev.omatheusmesmo.ahem.support.Owners;
import dev.omatheusmesmo.ahem.support.Rows;
import dev.omatheusmesmo.ahem.support.StatusChangeRecorder;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;

@QuarkusTest
@TestProfile(PublicationEngineTest.EngineTestProfile.class)
class PublicationEngineTest {

    private static final Instant T0 = Instant.parse("2026-12-17T10:00:00Z");

    @Inject
    PublicationDispatcher dispatcher;

    @Inject
    PublicationStepExecutor executor;

    @Inject
    PublicationClaimRepository claims;

    @Inject
    PublicationRepository publications;

    @Inject
    PublicationStepRepository steps;

    @Inject
    SocialAccountRepository accounts;

    @Inject
    FakePublisher fakePublisher;

    @Inject
    MutableClock clock;

    @Inject
    StatusChangeRecorder events;

    @Inject
    EntityManager entityManager;

    private UUID createdAccountId;

    @BeforeEach
    void setUp() {
        fakePublisher.reset();
        events.reset();
        clock.fix(T0);
        createdAccountId = UUID.randomUUID();
        Rows.across(
                () -> accounts.save(new SocialAccount(createdAccountId, Owners.admin(), Network.X, "ext-" + createdAccountId,
                        "@test-" + createdAccountId, "Test Account", AccountStatus.ACTIVE, T0, T0)));
    }

    @AfterEach
    void tearDown() {
        clock.reset();
        fakePublisher.reset();
        events.reset();
        if (createdAccountId != null) {
            deleteAccountData(createdAccountId);
        }
    }

    @Test
    void publishesThreeStepPlanInOrderAndFiresStatusEvents() {
        UUID pubId = insertApproved(createdAccountId, Network.X, PublicationFormat.X_THREAD, T0);

        int claimed = dispatcher.dispatchDue();

        assertEquals(1, claimed);
        Publication done = publications.findByIdAcrossOwners(pubId).orElseThrow();
        assertEquals(PublicationStatus.PUBLISHED, done.status());
        assertEquals("x-post-" + pubId, done.externalId());
        assertEquals("https://x.com/user/status/" + pubId, done.permalink());
        assertEquals(T0, done.publishedAt());

        List<PublicationStep> storedSteps = Rows.across(() -> steps.findByPublication(Owners.admin(), pubId));
        assertEquals(3, storedSteps.size());
        assertEquals(List.of("upload-media", "create-post", "reply-link"),
                storedSteps.stream().map(PublicationStep::action).toList());
        assertTrue(storedSteps.stream().allMatch(step -> step.status() == PublicationStepStatus.DONE));

        List<RecordedCall> calls = fakePublisher.callsFor(pubId);
        assertEquals(List.of(0, 1, 2), calls.stream().map(RecordedCall::position).toList());

        List<PublicationStatusChanged> statusEvents = events.forPublication(pubId);
        assertEquals(2, statusEvents.size());
        assertEquals(PublicationStatus.APPROVED, statusEvents.get(0).from());
        assertEquals(PublicationStatus.PUBLISHING, statusEvents.get(0).to());
        assertEquals(PublicationStatus.PUBLISHING, statusEvents.get(1).from());
        assertEquals(PublicationStatus.PUBLISHED, statusEvents.get(1).to());
    }

    @Test
    void aClaimedPublicationMovedToALaterTimeIsSentAtTheNewTimeOnly() {
        UUID pubId = insertApproved(createdAccountId, Network.X, PublicationFormat.X_THREAD, T0);
        assertTrue(claims.claimDuePublicationsAcrossOwners(T0, false, "moved-test", T0.plusSeconds(600), 100)
                .contains(pubId));
        Instant later = T0.plus(Duration.ofHours(1));
        Publication claimed = publications.findByIdAcrossOwners(pubId).orElseThrow();
        Rows.across(() -> publications.save(claimed.transitionTo(PublicationStatus.SCHEDULED, T0)
                .scheduledFor(later, T0)
                .transitionTo(PublicationStatus.APPROVED, T0)));

        executor.execute(pubId, "moved-test");

        assertTrue(fakePublisher.callsFor(pubId).isEmpty());
        assertTrue(events.forPublication(pubId).isEmpty());
        Publication waiting = publications.findByIdAcrossOwners(pubId).orElseThrow();
        assertEquals(PublicationStatus.APPROVED, waiting.status());
        assertEquals(later, waiting.scheduledAt());
        assertNull(lockedBy(pubId));

        clock.advance(Duration.ofHours(1));
        assertEquals(1, dispatcher.dispatchDue());
        assertEquals(PublicationStatus.PUBLISHED, publications.findByIdAcrossOwners(pubId).orElseThrow().status());
    }

    @Test
    void crashAfterStepOneResumesAtStepTwoWithoutRepeatingStepOne() {
        UUID pubId = insertApproved(createdAccountId, Network.X, PublicationFormat.X_THREAD, T0);
        fakePublisher.scriptFor(pubId).crashAtStepOnce(1);

        SimulatedCrashError crash = null;
        try {
            dispatcher.dispatchDue();
        } catch (SimulatedCrashError expected) {
            crash = expected;
        }
        assertNotNull(crash);

        List<PublicationStep> midSteps = Rows.across(() -> steps.findByPublication(Owners.admin(), pubId));
        assertEquals(PublicationStepStatus.DONE, midSteps.get(0).status());
        assertEquals(PublicationStepStatus.IN_PROGRESS, midSteps.get(1).status());
        assertEquals(PublicationStepStatus.PENDING, midSteps.get(2).status());
        assertEquals(PublicationStatus.PUBLISHING, publications.findByIdAcrossOwners(pubId).orElseThrow().status());

        assertEquals(0, dispatcher.dispatchDue());

        clock.advance(Duration.ofMinutes(3));
        assertEquals(1, dispatcher.dispatchDue());

        Publication finished = publications.findByIdAcrossOwners(pubId).orElseThrow();
        assertEquals(PublicationStatus.PUBLISHED, finished.status());
        assertEquals(List.of(0, 1, 1, 2),
                fakePublisher.callsFor(pubId).stream().map(RecordedCall::position).toList());
    }

    @Test
    void dynamicStepAppendExtendsPlanAndCompletesInOrder() {
        UUID pubId = insertApproved(createdAccountId, Network.X, PublicationFormat.X_THREAD, T0);
        fakePublisher.scriptFor(pubId).withPlan(List.of("init-video")).appendOnStep(0, List.of("part-1", "finalize"));

        assertEquals(1, dispatcher.dispatchDue());

        Publication finished = publications.findByIdAcrossOwners(pubId).orElseThrow();
        assertEquals(PublicationStatus.PUBLISHED, finished.status());
        List<PublicationStep> stored = Rows.across(() -> steps.findByPublication(Owners.admin(), pubId));
        assertEquals(List.of("init-video", "part-1", "finalize"), stored.stream().map(PublicationStep::action).toList());
        assertEquals(List.of(0, 1, 2), fakePublisher.callsFor(pubId).stream().map(RecordedCall::position).toList());
    }

    @Test
    void retryableFailureBacksOffHonouringRetryAfterAndSucceedsThenExhaustsWhenAlwaysFailing() {
        UUID recoveringId = insertApproved(createdAccountId, Network.X, PublicationFormat.X_THREAD, T0);
        fakePublisher.scriptFor(recoveringId).failStepOnce(1,
                new StepResult.Retryable("rate limited", Duration.ofSeconds(30)));

        assertEquals(1, dispatcher.dispatchDue());
        assertEquals(PublicationStatus.PUBLISHING, publications.findByIdAcrossOwners(recoveringId).orElseThrow().status());
        PublicationStep step1 = Rows.across(() -> steps.findByPublication(Owners.admin(), recoveringId)).get(1);
        assertEquals(PublicationStepStatus.WAITING, step1.status());
        assertEquals(1, step1.attempts());
        assertEquals(T0.plusSeconds(30), step1.nextAttemptAt());

        clock.advance(Duration.ofSeconds(15));
        assertEquals(0, dispatcher.dispatchDue());

        clock.advance(Duration.ofSeconds(15));
        assertEquals(1, dispatcher.dispatchDue());
        assertEquals(PublicationStatus.PUBLISHED, publications.findByIdAcrossOwners(recoveringId).orElseThrow().status());

        UUID failingId = insertApproved(createdAccountId, Network.X, PublicationFormat.X_THREAD, T0.plusSeconds(31));
        fakePublisher.scriptFor(failingId).failStepAlways(1, new StepResult.Retryable("503 upstream down"));

        clock.advance(Duration.ofSeconds(1));
        assertEquals(1, dispatcher.dispatchDue());
        assertEquals(PublicationStatus.PUBLISHING, publications.findByIdAcrossOwners(failingId).orElseThrow().status());

        clock.advance(Duration.ofMinutes(1));
        assertEquals(1, dispatcher.dispatchDue());
        assertEquals(PublicationStatus.PUBLISHING, publications.findByIdAcrossOwners(failingId).orElseThrow().status());

        clock.advance(Duration.ofMinutes(1));
        assertEquals(1, dispatcher.dispatchDue());
        Publication failed = publications.findByIdAcrossOwners(failingId).orElseThrow();
        assertEquals(PublicationStatus.FAILED, failed.status());
        assertEquals("503 upstream down", failed.failureReason());
        assertEquals(3, Rows.across(() -> steps.findByPublication(Owners.admin(), failingId)).get(1).attempts());
        assertEquals(PublicationStepStatus.FAILED,
                Rows.across(() -> steps.findByPublication(Owners.admin(), failingId)).get(1).status());
    }

    @Test
    void waitRepollsWithoutConsumingAttemptsAndFailsPastMaxWaits() {
        UUID successId = insertApproved(createdAccountId, Network.X, PublicationFormat.X_THREAD, T0);
        fakePublisher.scriptFor(successId).waitStepNTimes(1, 2, Duration.ofSeconds(10));

        assertEquals(1, dispatcher.dispatchDue());
        assertEquals(1, Rows.across(() -> steps.findByPublication(Owners.admin(), successId)).get(1).waitCount());
        assertEquals(0, Rows.across(() -> steps.findByPublication(Owners.admin(), successId)).get(1).attempts());

        clock.advance(Duration.ofSeconds(10));
        assertEquals(1, dispatcher.dispatchDue());
        assertEquals(2, Rows.across(() -> steps.findByPublication(Owners.admin(), successId)).get(1).waitCount());
        assertEquals(0, Rows.across(() -> steps.findByPublication(Owners.admin(), successId)).get(1).attempts());

        clock.advance(Duration.ofSeconds(10));
        assertEquals(1, dispatcher.dispatchDue());
        assertEquals(PublicationStatus.PUBLISHED, publications.findByIdAcrossOwners(successId).orElseThrow().status());

        UUID tooLongId = insertApproved(createdAccountId, Network.X, PublicationFormat.X_THREAD, T0.plusSeconds(30));
        fakePublisher.scriptFor(tooLongId).failStepAlways(1, new StepResult.Wait(Duration.ofSeconds(5)));

        clock.advance(Duration.ofSeconds(10));
        assertEquals(1, dispatcher.dispatchDue());
        clock.advance(Duration.ofSeconds(5));
        assertEquals(1, dispatcher.dispatchDue());
        clock.advance(Duration.ofSeconds(5));
        assertEquals(1, dispatcher.dispatchDue());

        Publication failed = publications.findByIdAcrossOwners(tooLongId).orElseThrow();
        assertEquals(PublicationStatus.FAILED, failed.status());
        assertTrue(failed.failureReason().contains("maximum wait"));
    }

    @Test
    void fatalPolicyRejectionAndNeedsAttentionDoNotRetry() {
        UUID fatalId = insertApproved(createdAccountId, Network.X, PublicationFormat.X_THREAD, T0);
        fakePublisher.scriptFor(fatalId).failStepAlways(0, new StepResult.Fatal("Duplicate post rejected by X"));

        assertEquals(1, dispatcher.dispatchDue());
        Publication fatal = publications.findByIdAcrossOwners(fatalId).orElseThrow();
        assertEquals(PublicationStatus.FAILED, fatal.status());
        assertEquals("Duplicate post rejected by X", fatal.failureReason());
        assertEquals(1, fakePublisher.callsFor(fatalId).size());

        UUID attentionId = insertApproved(createdAccountId, Network.X, PublicationFormat.X_THREAD, T0);
        fakePublisher.scriptFor(attentionId).failStepAlways(0, new StepResult.NeedsAttention("Insufficient credits"));

        assertEquals(1, dispatcher.dispatchDue());
        Publication attention = publications.findByIdAcrossOwners(attentionId).orElseThrow();
        assertEquals(PublicationStatus.NEEDS_ATTENTION, attention.status());
        assertEquals("Insufficient credits", attention.failureReason());
        assertEquals(1, fakePublisher.callsFor(attentionId).size());
    }

    @Test
    void nativeImageSupportFailureMovesPublicationToNeedsAttention() {
        UUID publicationId = insertApproved(createdAccountId, Network.X, PublicationFormat.X_THREAD, T0);
        fakePublisher.scriptFor(publicationId).intercept(0, ignored -> {
            throw new ImageTranscodingUnavailableException(new UnsatisfiedLinkError("missing image library"));
        });

        assertEquals(1, dispatcher.dispatchDue());

        Publication publication = publications.findByIdAcrossOwners(publicationId).orElseThrow();
        assertEquals(PublicationStatus.NEEDS_ATTENTION, publication.status());
        assertTrue(publication.failureReason().contains("Native AWT image support is unavailable"));
        assertEquals(1, fakePublisher.callsFor(publicationId).size());
    }

    @Test
    void unapprovedAndLatePublicationsAndDailyCapAreEnforced() {
        UUID draftId = insertWithStatus(createdAccountId, Network.X, PublicationFormat.X_THREAD,
                PublicationStatus.DRAFT, null);
        UUID scheduledId = insertWithStatus(createdAccountId, Network.X, PublicationFormat.X_THREAD,
                PublicationStatus.SCHEDULED, T0.minusSeconds(10));

        assertEquals(0, dispatcher.dispatchDue());
        assertEquals(PublicationStatus.DRAFT, publications.findByIdAcrossOwners(draftId).orElseThrow().status());
        assertEquals(PublicationStatus.SCHEDULED, publications.findByIdAcrossOwners(scheduledId).orElseThrow().status());

        UUID lateId = insertApproved(createdAccountId, Network.X, PublicationFormat.X_THREAD, T0.minus(Duration.ofHours(3)));
        assertEquals(1, dispatcher.dispatchDue());
        Publication late = publications.findByIdAcrossOwners(lateId).orElseThrow();
        assertEquals(PublicationStatus.NEEDS_ATTENTION, late.status());
        assertTrue(late.failureReason().contains("lateness"));
        assertTrue(fakePublisher.callsFor(lateId).isEmpty());

        for (int i = 0; i < 3; i++) {
            UUID capPub = insertApproved(createdAccountId, Network.X, PublicationFormat.X_THREAD, T0);
            assertEquals(1, dispatcher.dispatchDue());
            assertEquals(PublicationStatus.PUBLISHED, publications.findByIdAcrossOwners(capPub).orElseThrow().status());
        }
        UUID overCapId = insertApproved(createdAccountId, Network.X, PublicationFormat.X_THREAD, T0);
        assertEquals(1, dispatcher.dispatchDue());
        Publication overCap = publications.findByIdAcrossOwners(overCapId).orElseThrow();
        assertEquals(PublicationStatus.NEEDS_ATTENTION, overCap.status());
        assertTrue(overCap.failureReason().contains("Daily publishing cap"));
        assertTrue(fakePublisher.callsFor(overCapId).isEmpty());
    }

    @Test
    void thePublicationOfOneUserNeverGoesToTheAccountOfAnother() {
        UUID foreign = insertAccount(insertUser(), Network.X, "ext-" + UUID.randomUUID());
        try {
            UUID pubId = insertApproved(foreign, Network.X, PublicationFormat.X_THREAD, T0);

            assertEquals(1, dispatcher.dispatchDue());

            Publication refused = publications.findByIdAcrossOwners(pubId).orElseThrow();
            assertEquals(PublicationStatus.NEEDS_ATTENTION, refused.status());
            assertTrue(refused.failureReason().contains("not connected for its owner"));
            assertTrue(fakePublisher.callsFor(pubId).isEmpty());
        } finally {
            deleteAccountData(foreign);
        }
    }

    @Test
    void twoUsersOfTheSameChannelShareItsDailyCap() {
        UUID other = insertUser();
        UUID twin = insertAccount(other, Network.X, "ext-" + createdAccountId);
        try {
            for (int i = 0; i < 3; i++) {
                insertApproved(createdAccountId, Network.X, PublicationFormat.X_THREAD, T0);
                assertEquals(1, dispatcher.dispatchDue());
            }
            UUID pubId = insert(other, twin, PublicationFormat.X_THREAD, PublicationStatus.APPROVED, T0);

            assertEquals(1, dispatcher.dispatchDue());

            Publication overCap = publications.findByIdAcrossOwners(pubId).orElseThrow();
            assertEquals(PublicationStatus.NEEDS_ATTENTION, overCap.status());
            assertTrue(overCap.failureReason().contains("Daily publishing cap"));
        } finally {
            deleteAccountData(twin);
        }
    }

    @Test
    void concurrentDispatchersNeverExecuteSameStepTwiceAndSerializePerAccount() throws Exception {
        UUID pubId = insertApproved(createdAccountId, Network.X, PublicationFormat.X_THREAD, T0.minusSeconds(1));
        UUID secondPubId = insertApproved(createdAccountId, Network.X, PublicationFormat.X_THREAD, T0);

        CountDownLatch insideStep = new CountDownLatch(1);
        CountDownLatch releaseStep = new CountDownLatch(1);
        AtomicInteger concurrentExecutions = new AtomicInteger();

        fakePublisher.scriptFor(pubId).intercept(1, context -> {
            concurrentExecutions.incrementAndGet();
            insideStep.countDown();
            try {
                assertTrue(releaseStep.await(5, TimeUnit.SECONDS));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return StepResult.Done.of("step-1");
        });

        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            Future<Integer> workerOne = pool.submit(() -> dispatcher.dispatchDue("worker-1"));
            assertTrue(insideStep.await(5, TimeUnit.SECONDS));

            Future<Integer> workerTwo = pool.submit(() -> dispatcher.dispatchDue("worker-2"));
            int secondClaimed = workerTwo.get(5, TimeUnit.SECONDS);
            assertEquals(0, secondClaimed);

            releaseStep.countDown();
            assertEquals(1, workerOne.get(5, TimeUnit.SECONDS));
        }

        assertEquals(1, concurrentExecutions.get());
        assertEquals(PublicationStatus.PUBLISHED, publications.findByIdAcrossOwners(pubId).orElseThrow().status());
        assertEquals(PublicationStatus.APPROVED, publications.findByIdAcrossOwners(secondPubId).orElseThrow().status());

        assertEquals(1, dispatcher.dispatchDue("worker-2"));
        assertEquals(PublicationStatus.PUBLISHED, publications.findByIdAcrossOwners(secondPubId).orElseThrow().status());
    }

    @Test
    void missingPublisherMovesPublicationToNeedsAttention() {
        UUID igAccountId = insertAccount(Network.INSTAGRAM);
        try {
            UUID pubId = insertApproved(igAccountId, Network.INSTAGRAM, PublicationFormat.INSTAGRAM_CAROUSEL, T0);

            assertEquals(1, dispatcher.dispatchDue());
            Publication attention = publications.findByIdAcrossOwners(pubId).orElseThrow();
            assertEquals(PublicationStatus.NEEDS_ATTENTION, attention.status());
            assertTrue(attention.failureReason().contains("No publisher configured"));
        } finally {
            deleteAccountData(igAccountId);
        }
    }

    private Object lockedBy(UUID publicationId) {
        return Rows.across(() -> QuarkusTransaction.requiringNew().call(() -> entityManager
                .createNativeQuery("select locked_by from publication where id = :id")
                .setParameter("id", publicationId).getSingleResult()));
    }

    private UUID insertUser() {
        UUID id = UUID.randomUUID();
        Rows.across(() -> QuarkusTransaction.requiringNew().run(() -> entityManager
                .createNativeQuery("""
                        insert into app_user (id, username, password_hash, totp_enabled, session_version,
                            failed_attempts, created_at, updated_at, instance_role, role_ceiling, status)
                        values (:id, :username, '!', false, 1, 0, now(), now(), 'USER', 'APPROVER', 'ACTIVE')
                        """)
                .setParameter("id", id)
                .setParameter("username", "engine-" + id)
                .executeUpdate()));
        return id;
    }

    UUID insertAccount(Network network) {
        return insertAccount(Owners.admin(), network, "ext-" + UUID.randomUUID());
    }

    UUID insertAccount(UUID owner, Network network, String externalId) {
        UUID id = UUID.randomUUID();
        Rows.across(() -> accounts.save(new SocialAccount(id, owner, network, externalId, "@test-" + id, "Test Account",
                AccountStatus.ACTIVE, T0, T0)));
        return id;
    }

    UUID insertApproved(UUID accountId, Network network, PublicationFormat format, Instant scheduledAt) {
        return insertWithStatus(accountId, network, format, PublicationStatus.APPROVED, scheduledAt);
    }

    UUID insertWithStatus(UUID accountId, Network network, PublicationFormat format, PublicationStatus status,
            Instant scheduledAt) {
        return insert(Owners.admin(), accountId, format, status, scheduledAt);
    }

    UUID insert(UUID owner, UUID accountId, PublicationFormat format, PublicationStatus status, Instant scheduledAt) {
        UUID pubId = UUID.randomUUID();
        Publication draft = Publication.draft(pubId, owner, null, accountId, format, false,
                List.of(new PublicationItem(UUID.randomUUID(), 0, "Title", "Post body")), T0);
        Publication moved = draft;
        if (scheduledAt != null) {
            moved = moved.scheduledFor(scheduledAt, T0);
        }
        if (status == PublicationStatus.SCHEDULED || status == PublicationStatus.APPROVED) {
            moved = moved.transitionTo(PublicationStatus.SCHEDULED, T0);
        }
        if (status == PublicationStatus.APPROVED) {
            moved = moved.transitionTo(PublicationStatus.APPROVED, T0);
        }
        Publication saved = moved;
        Rows.across(() -> publications.save(saved));
        return pubId;
    }

    void deleteAccountData(UUID accountId) {
        Rows.across(() -> QuarkusTransaction.requiringNew().run(() -> {
            entityManager.createNativeQuery("delete from publication where account_id = :accountId")
                    .setParameter("accountId", accountId).executeUpdate();
            entityManager.createNativeQuery("delete from social_account where id = :accountId")
                    .setParameter("accountId", accountId).executeUpdate();
        }));
    }

    public static final class EngineTestProfile implements QuarkusTestProfile {

        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of(
                    "ahem.scheduler.max-attempts", "3",
                    "ahem.scheduler.max-waits", "2",
                    "ahem.scheduler.base-backoff", "PT10S",
                    "ahem.scheduler.max-backoff", "PT60S",
                    "ahem.scheduler.max-lateness", "PT2H",
                    "ahem.scheduler.lease-duration", "PT2M",
                    "ahem.resilience.circuit-breaker-request-volume-threshold", "20",
                    "ahem.publishing.network-daily-caps.x", "3");
        }
    }
}
