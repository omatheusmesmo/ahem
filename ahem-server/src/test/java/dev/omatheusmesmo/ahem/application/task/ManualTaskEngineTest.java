package dev.omatheusmesmo.ahem.application.task;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.application.content.PublicationService;
import dev.omatheusmesmo.ahem.application.port.PublicationRepository;
import dev.omatheusmesmo.ahem.application.port.SocialAccountRepository;
import dev.omatheusmesmo.ahem.application.publishing.PublicationDispatcher;
import dev.omatheusmesmo.ahem.application.publishing.StepResult;
import dev.omatheusmesmo.ahem.domain.AccountStatus;
import dev.omatheusmesmo.ahem.domain.DomainException;
import dev.omatheusmesmo.ahem.domain.ManualTask;
import dev.omatheusmesmo.ahem.domain.ManualTaskStatus;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Publication;
import dev.omatheusmesmo.ahem.domain.PublicationFormat;
import dev.omatheusmesmo.ahem.domain.PublicationItem;
import dev.omatheusmesmo.ahem.domain.PublicationStatus;
import dev.omatheusmesmo.ahem.domain.SocialAccount;
import dev.omatheusmesmo.ahem.support.FakePublisher;
import dev.omatheusmesmo.ahem.support.MutableClock;
import dev.omatheusmesmo.ahem.support.Owners;
import dev.omatheusmesmo.ahem.support.Rows;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;

@QuarkusTest
@TestProfile(ManualTaskEngineTest.TaskEngineProfile.class)
class ManualTaskEngineTest {

    private static final Instant T0 = Instant.parse("2026-12-17T10:00:00Z");

    @Inject
    PublicationDispatcher dispatcher;

    @Inject
    PublicationService publicationService;

    @Inject
    PublicationRepository publications;

    @Inject
    SocialAccountRepository accounts;

    @Inject
    ManualTasks manualTasks;

    @Inject
    FakePublisher fakePublisher;

    @Inject
    MutableClock clock;

    @Inject
    EntityManager entityManager;

    private UUID accountId;

    @BeforeEach
    void setUp() {
        fakePublisher.reset();
        clock.fix(T0);
        accountId = UUID.randomUUID();
        Rows.across(() -> accounts
                .save(new SocialAccount(accountId, Owners.admin(), Network.X, "ext-" + accountId, "@task-" + accountId,
                        "Task Test Account", AccountStatus.ACTIVE, T0, T0)));
    }

    @AfterEach
    void tearDown() {
        clock.reset();
        fakePublisher.reset();
        if (accountId != null) {
            Rows.across(() -> QuarkusTransaction.requiringNew().run(() -> {
                entityManager.createNativeQuery("delete from publication where account_id = :accountId")
                        .setParameter("accountId", accountId).executeUpdate();
                entityManager.createNativeQuery("delete from social_account where id = :accountId")
                        .setParameter("accountId", accountId).executeUpdate();
            }));
        }
    }

    @Test
    void openingSameTaskKindTwiceCreatesOneRow() {
        UUID pubId = insertApproved(T0);

        ManualTask first = Rows.across(() -> manualTasks.open(Owners.admin(), pubId, "INSTAGRAM_AI_LABEL", "Turn on AI label",
                "Open the post and enable the AI label.", "https://instagram.test/p/1"));
        ManualTask second = Rows.across(() -> manualTasks.open(Owners.admin(), pubId, "INSTAGRAM_AI_LABEL", "Different title",
                "Different instructions", "https://instagram.test/p/2"));

        assertEquals(first.id(), second.id());
        assertEquals("Turn on AI label", second.title());
        assertEquals(1L, countTasks(pubId));
    }

    @Test
    void needsAttentionOpensTaskWithReasonAndSuccessfulRetryClosesIt() {
        UUID pubId = insertApproved(T0);
        String reason = "Insufficient credits on account";
        fakePublisher.scriptFor(pubId).failStepOnce(0, new StepResult.NeedsAttention(reason));

        assertEquals(1, dispatcher.dispatchDue());

        Publication attention = publications.findByIdAcrossOwners(pubId).orElseThrow();
        assertEquals(PublicationStatus.NEEDS_ATTENTION, attention.status());

        List<ManualTask> openTasks = Rows.across(() -> manualTasks.findOpenByPublicationIds(Owners.admin(), List.of(pubId)));
        assertEquals(1, openTasks.size());
        ManualTask task = openTasks.getFirst();
        assertEquals(ManualTasks.NEEDS_ATTENTION_KIND, task.kind());
        assertEquals(ManualTaskStatus.OPEN, task.status());
        assertEquals(reason, task.instructions());

        clock.fix(T0.plusSeconds(60));
        Rows.across(() -> publicationService.retry(Owners.admin(), pubId));
        assertEquals(PublicationStatus.APPROVED, publications.findByIdAcrossOwners(pubId).orElseThrow().status());

        assertEquals(1, dispatcher.dispatchDue());
        assertEquals(PublicationStatus.PUBLISHED, publications.findByIdAcrossOwners(pubId).orElseThrow().status());

        assertTrue(Rows.across(() -> manualTasks.findOpenByPublicationIds(Owners.admin(), List.of(pubId))).isEmpty());
        ManualTask closed = Rows
                .across(() -> manualTasks.list(Owners.admin(), ManualTaskStatus.DONE, null, PageRequest.first(100))).stream()
                .filter(t -> t.id().equals(task.id()))
                .findFirst()
                .orElseThrow();
        assertEquals(ManualTaskStatus.DONE, closed.status());
        assertNotNull(closed.completedAt());
    }

    @Test
    void completeAndDismissEnforceTerminalStatesIdempotently() {
        UUID pubId = insertApproved(T0);
        ManualTask first = Rows.across(() -> manualTasks.open(Owners.admin(), pubId, "KIND_A", "Task A", "Do A", null));
        ManualTask second = Rows.across(() -> manualTasks.open(Owners.admin(), pubId, "KIND_B", "Task B", "Do B", null));

        ManualTask completed = Rows.across(() -> manualTasks.complete(Owners.admin(), first.id()));
        assertEquals(ManualTaskStatus.DONE, completed.status());
        assertNotNull(completed.completedAt());
        assertEquals(ManualTaskStatus.DONE, Rows.across(() -> manualTasks.complete(Owners.admin(), first.id())).status());
        assertThrows(DomainException.class, () -> Rows.across(() -> manualTasks.dismiss(Owners.admin(), first.id())));

        ManualTask dismissed = Rows.across(() -> manualTasks.dismiss(Owners.admin(), second.id()));
        assertEquals(ManualTaskStatus.DISMISSED, dismissed.status());
        assertNotNull(dismissed.completedAt());
        assertEquals(ManualTaskStatus.DISMISSED, Rows.across(() -> manualTasks.dismiss(Owners.admin(), second.id())).status());
        assertThrows(DomainException.class, () -> Rows.across(() -> manualTasks.complete(Owners.admin(), second.id())));
    }

    private UUID insertApproved(Instant scheduledAt) {
        UUID pubId = UUID.randomUUID();
        Publication pub = Publication.draft(pubId, Owners.admin(), null, accountId, PublicationFormat.X_THREAD, false,
                List.of(new PublicationItem(UUID.randomUUID(), 0, "Title", "Body")), T0)
                .scheduledFor(scheduledAt, T0)
                .transitionTo(PublicationStatus.SCHEDULED, T0)
                .transitionTo(PublicationStatus.APPROVED, T0);
        Rows.across(() -> publications.save(pub));
        return pubId;
    }

    private long countTasks(UUID pubId) {
        return Rows.across(() -> QuarkusTransaction.requiringNew().call(() -> ((Number) entityManager
                .createNativeQuery("select count(*) from manual_task where publication_id = :pubId")
                .setParameter("pubId", pubId)
                .getSingleResult()).longValue()));
    }

    public static final class TaskEngineProfile implements QuarkusTestProfile {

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
                    "ahem.publishing.network-daily-caps.x", "10");
        }
    }
}
