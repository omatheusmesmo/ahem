package dev.omatheusmesmo.ahem.application.publishing;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URL;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;

import org.jboss.logging.MDC;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.application.logging.LogField;
import dev.omatheusmesmo.ahem.application.oauth.TokenRefusedException;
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
import dev.omatheusmesmo.ahem.support.CapturedLog;
import dev.omatheusmesmo.ahem.support.FakePublisher;
import dev.omatheusmesmo.ahem.support.FakePublisher.RecordedCall;
import dev.omatheusmesmo.ahem.support.MutableClock;
import dev.omatheusmesmo.ahem.support.Owners;
import dev.omatheusmesmo.ahem.support.Rows;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import io.smallrye.faulttolerance.api.CircuitBreakerState;

@QuarkusTest
@TestProfile(ResilienceTest.ResilienceTestProfile.class)
class ResilienceTest {

    private static final Instant T0 = Instant.parse("2026-12-20T12:00:00Z");

    @TestHTTPResource(value = "/health/group/networks", management = true)
    URL networksGroup;

    @TestHTTPResource(value = "/health/ready", management = true)
    URL readiness;

    @Inject
    PublicationDispatcher dispatcher;

    @Inject
    NetworkResilience resilience;

    @Inject
    PublicationClaimRepository claimRepository;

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
    EntityManager entityManager;

    private UUID accountId;

    @BeforeEach
    void setUp() {
        dispatcher.resumeDispatching();
        resilience.resetAllCircuitBreakers();
        fakePublisher.reset();
        clock.fix(T0);
        accountId = insertAccount(Network.X);
    }

    @AfterEach
    void tearDown() {
        dispatcher.resumeDispatching();
        resilience.resetAllCircuitBreakers();
        fakePublisher.reset();
        clock.reset();
        if (accountId != null) {
            deleteAccountData(accountId);
        }
    }

    @Test
    void hangingProviderIsCutOffByTimeoutAndStepBecomesRetryable() {
        UUID pubId = insertApproved(accountId, T0);
        fakePublisher.scriptFor(pubId).intercept(0, context -> {
            try {
                Thread.sleep(5_000L);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
            return StepResult.Done.of("should-not-finish");
        });

        assertEquals(1, dispatcher.dispatchDue());

        Publication current = publications.findByIdAcrossOwners(pubId).orElseThrow();
        assertEquals(PublicationStatus.PUBLISHING, current.status());
        PublicationStep step0 = Rows.across(() -> steps.findByPublication(Owners.admin(), pubId)).get(0);
        assertEquals(PublicationStepStatus.WAITING, step0.status());
        assertEquals(1, step0.attempts());
        assertNotNull(step0.lastError());
        assertTrue(step0.lastError().toLowerCase().contains("timed out"));
    }

    @Test
    void repeatedFailuresOpenCircuitVisibleInHealthWithoutFailingReadiness() {
        UUID first = insertApproved(accountId, T0);
        fakePublisher.scriptFor(first).failStepAlways(0, new StepResult.Retryable("503 upstream"));
        assertEquals(1, dispatcher.dispatchDue());
        assertEquals(CircuitBreakerState.CLOSED, resilience.circuitState(Network.X));

        UUID secondAccount = insertAccount(Network.X);
        try {
            UUID second = insertApproved(secondAccount, T0);
            fakePublisher.scriptFor(second).failStepAlways(0, new StepResult.Retryable("503 upstream"));
            assertEquals(1, dispatcher.dispatchDue());

            assertEquals(CircuitBreakerState.OPEN, resilience.circuitState(Network.X));

            given()
                    .when().get(networksGroup)
                    .then()
                    .statusCode(503)
                    .body("status", equalTo("DOWN"))
                    .body("checks.find { it.name == 'Network circuit breakers' }.status", equalTo("DOWN"))
                    .body("checks.find { it.name == 'Network circuit breakers' }.data.x", equalTo("OPEN"));

            given()
                    .when().get(readiness)
                    .then()
                    .statusCode(200)
                    .body("status", equalTo("UP"));
        } finally {
            deleteAccountData(secondAccount);
        }
    }

    @Test
    void theOpenCircuitOfOneUserDoesNotBlockAnother() {
        UUID failingUser = UUID.randomUUID();
        CapturedLog log = CapturedLog.open();
        try {
            for (int attempt = 0; attempt < 2; attempt++) {
                resilience.execute(failingUser, Network.X, "create-post",
                        () -> new StepResult.Retryable("429 for them"));
            }
            assertEquals("X", log.events("circuit_breaker.changed", "ownerId", failingUser).getFirst().get("network"));
        } finally {
            log.close();
        }
        assertEquals(CircuitBreakerState.OPEN, resilience.circuitState(Network.X));

        StepResult other = resilience.execute(UUID.randomUUID(), Network.X, "create-post",
                () -> StepResult.Done.of("sent"));

        assertTrue(other instanceof StepResult.Done);
    }

    @Test
    void refusedTokensDoNotOpenTheCircuitBreaker() {
        UUID owner = UUID.randomUUID();

        for (int attempt = 0; attempt < 2; attempt++) {
            assertThrows(TokenRefusedException.class, () -> resilience.execute(owner, Network.X, "create-post",
                    () -> {
                        throw new TokenRefusedException("refused");
                    }));
        }

        assertEquals(CircuitBreakerState.CLOSED, resilience.circuitState(Network.X));
    }

    @Test
    void fatalPolicyFailuresDoNotOpenCircuitBreaker() {
        UUID first = insertApproved(accountId, T0);
        fakePublisher.scriptFor(first).failStepAlways(0, new StepResult.Fatal("Duplicate post"));
        assertEquals(1, dispatcher.dispatchDue());

        UUID second = insertApproved(accountId, T0);
        fakePublisher.scriptFor(second).failStepAlways(0, new StepResult.NeedsAttention("Permission denied"));
        assertEquals(1, dispatcher.dispatchDue());

        assertEquals(CircuitBreakerState.CLOSED, resilience.circuitState(Network.X));
    }

    @Test
    void mdcContainsExecutionContextAndIsClearedAfterStep() {
        UUID pubId = insertApproved(accountId, T0);
        AtomicReference<String> capturedPubId = new AtomicReference<>();
        AtomicReference<String> capturedNetwork = new AtomicReference<>();
        AtomicReference<String> capturedPosition = new AtomicReference<>();

        fakePublisher.scriptFor(pubId).intercept(1, context -> {
            capturedPubId.set((String) MDC.get(LogField.PUBLICATION_ID));
            capturedNetwork.set((String) MDC.get(LogField.NETWORK));
            capturedPosition.set((String) MDC.get(LogField.STEP_POSITION));
            return StepResult.Done.of("step-1");
        });

        assertEquals(1, dispatcher.dispatchDue());

        assertEquals(pubId.toString(), capturedPubId.get());
        assertEquals("X", capturedNetwork.get());
        assertEquals("1", capturedPosition.get());
        assertNull(MDC.get(LogField.PUBLICATION_ID));
        assertNull(MDC.get(LogField.NETWORK));
        assertNull(MDC.get(LogField.STEP_POSITION));
    }

    @Test
    void gracefulShutdownFinishesRunningStepReleasesLeaseAndResumesOnRestart() throws Exception {
        UUID pubId = insertApproved(accountId, T0);
        CountDownLatch insideStepOne = new CountDownLatch(1);
        CountDownLatch allowStepOneToFinish = new CountDownLatch(1);

        fakePublisher.scriptFor(pubId).intercept(1, context -> {
            insideStepOne.countDown();
            try {
                assertTrue(allowStepOneToFinish.await(5, TimeUnit.SECONDS));
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
            return StepResult.Done.of("step-1-ok");
        });

        try (ExecutorService pool = Executors.newSingleThreadExecutor()) {
            Future<Integer> running = pool.submit(() -> dispatcher.dispatchDue("worker-shutdown"));
            assertTrue(insideStepOne.await(5, TimeUnit.SECONDS));

            dispatcher.beginShutdown();
            assertEquals(0, dispatcher.dispatchDue("worker-other"));

            allowStepOneToFinish.countDown();
            assertEquals(1, running.get(5, TimeUnit.SECONDS));
        }

        List<PublicationStep> midSteps = Rows.across(() -> steps.findByPublication(Owners.admin(), pubId));
        assertEquals(PublicationStepStatus.DONE, midSteps.get(0).status());
        assertEquals(PublicationStepStatus.DONE, midSteps.get(1).status());
        assertEquals(PublicationStepStatus.PENDING, midSteps.get(2).status());
        assertEquals(PublicationStatus.PUBLISHING, publications.findByIdAcrossOwners(pubId).orElseThrow().status());

        Object lockedUntil = Rows.across(() -> QuarkusTransaction.requiringNew().call(() -> entityManager
                .createNativeQuery("select locked_until from publication where id = :id")
                .setParameter("id", pubId)
                .getSingleResult()));
        assertNull(lockedUntil);

        dispatcher.resumeDispatching();
        assertEquals(1, dispatcher.dispatchDue("worker-restarted"));

        assertEquals(PublicationStatus.PUBLISHED, publications.findByIdAcrossOwners(pubId).orElseThrow().status());
        assertEquals(List.of(0, 1, 2),
                fakePublisher.callsFor(pubId).stream().map(RecordedCall::position).toList());
    }

    @Test
    void releasingForOneWorkerKeepsTheLeaseAnotherWorkerHolds() {
        UUID pubId = insertApproved(accountId, T0);
        claimRepository.renewLease(pubId, "worker-holder", T0.plusSeconds(60));

        claimRepository.releaseLease(pubId, "worker-stale");
        assertEquals("worker-holder", leaseHolder(pubId));

        claimRepository.releaseLease(pubId, "worker-holder");
        assertNull(leaseHolder(pubId));
    }

    @Test
    void retryAfterParserHandlesSecondsHttpDateIsoEpochAndInstagramUsage() {
        Clock fixed = Clock.fixed(T0, ZoneOffset.UTC);
        assertEquals(Duration.ofSeconds(45), RetryAfterParser.parseRetryAfter("45", fixed));
        assertEquals(Duration.ofSeconds(60),
                RetryAfterParser.parseRetryAfter("Sun, 20 Dec 2026 12:01:00 GMT", fixed));
        assertEquals(Duration.ofSeconds(90),
                RetryAfterParser.parseRetryAfter("2026-12-20T12:01:30Z", fixed));
        assertEquals(Duration.ofSeconds(120),
                RetryAfterParser.parseEpochSecondsReset(String.valueOf(T0.plusSeconds(120).getEpochSecond()),
                        fixed, Duration.ofMinutes(1)));
        String usage = """
                {"acct":[{"call_count":100,"estimated_time_to_regain_access":12}]}
                """;
        assertEquals(Duration.ofMinutes(12), RetryAfterParser.parseInstagramBusinessUseCaseDelay(usage));
        assertEquals(Duration.ofMinutes(12), RetryAfterParser.max(Duration.ofSeconds(30), Duration.ofMinutes(12)));
    }

    private Object leaseHolder(UUID pubId) {
        return Rows.across(() -> QuarkusTransaction.requiringNew().call(() -> entityManager
                .createNativeQuery("select locked_by from publication where id = :id")
                .setParameter("id", pubId)
                .getSingleResult()));
    }

    private UUID insertAccount(Network network) {
        UUID id = UUID.randomUUID();
        Rows.across(() -> accounts
                .save(new SocialAccount(id, Owners.admin(), network, "ext-" + id, "@res-" + id, "Resilience Account",
                        AccountStatus.ACTIVE, T0, T0)));
        return id;
    }

    private UUID insertApproved(UUID ownerAccountId, Instant scheduledAt) {
        UUID pubId = UUID.randomUUID();
        Publication pub = Publication.draft(pubId, Owners.admin(), null, ownerAccountId, PublicationFormat.X_THREAD, false,
                List.of(new PublicationItem(UUID.randomUUID(), 0, "Title", "Body")), T0)
                .scheduledFor(scheduledAt, T0)
                .transitionTo(PublicationStatus.SCHEDULED, T0)
                .transitionTo(PublicationStatus.APPROVED, T0);
        Rows.across(() -> publications.save(pub));
        return pubId;
    }

    private void deleteAccountData(UUID targetAccountId) {
        Rows.across(() -> QuarkusTransaction.requiringNew().run(() -> {
            entityManager.createNativeQuery("delete from publication where account_id = :accountId")
                    .setParameter("accountId", targetAccountId).executeUpdate();
            entityManager.createNativeQuery("delete from social_account where id = :accountId")
                    .setParameter("accountId", targetAccountId).executeUpdate();
        }));
    }

    public static final class ResilienceTestProfile implements QuarkusTestProfile {

        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of(
                    "ahem.resilience.timeout", "PT0.4S",
                    "ahem.resilience.upload-timeout", "PT1S",
                    "ahem.resilience.circuit-breaker-request-volume-threshold", "2",
                    "ahem.resilience.circuit-breaker-failure-ratio", "0.5",
                    "ahem.resilience.circuit-breaker-delay", "PT10S",
                    "ahem.resilience.circuit-breaker-success-threshold", "1",
                    "ahem.publishing.network-daily-caps.x", "20");
        }
    }
}
