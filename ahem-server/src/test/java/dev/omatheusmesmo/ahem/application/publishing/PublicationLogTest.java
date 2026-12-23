package dev.omatheusmesmo.ahem.application.publishing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;

import org.jboss.logging.MDC;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.application.port.PublicationRepository;
import dev.omatheusmesmo.ahem.application.port.SocialAccountRepository;
import dev.omatheusmesmo.ahem.domain.AccountStatus;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Publication;
import dev.omatheusmesmo.ahem.domain.PublicationFormat;
import dev.omatheusmesmo.ahem.domain.PublicationItem;
import dev.omatheusmesmo.ahem.domain.PublicationStatus;
import dev.omatheusmesmo.ahem.domain.SocialAccount;
import dev.omatheusmesmo.ahem.support.CapturedLog;
import dev.omatheusmesmo.ahem.support.CapturedLog.Line;
import dev.omatheusmesmo.ahem.support.FakePublisher;
import dev.omatheusmesmo.ahem.support.MutableClock;
import dev.omatheusmesmo.ahem.support.Owners;
import dev.omatheusmesmo.ahem.support.Rows;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
class PublicationLogTest {

    private static final Instant T0 = Instant.parse("2026-12-21T12:00:00Z");

    @Inject
    PublicationDispatcher dispatcher;

    @Inject
    PublicationRepository publications;

    @Inject
    SocialAccountRepository accounts;

    @Inject
    FakePublisher fakePublisher;

    @Inject
    MutableClock clock;

    @Inject
    EntityManager entityManager;

    private UUID accountId;
    private UUID otherAccountId;
    private UUID otherOwner;
    private CapturedLog log;

    @BeforeEach
    void setUp() {
        fakePublisher.reset();
        clock.fix(T0);
        Rows.across(() -> {
            otherOwner = user();
            accountId = account(Owners.admin());
            otherAccountId = account(otherOwner);
        });
        log = CapturedLog.open();
    }

    @AfterEach
    void tearDown() {
        log.close();
        clock.reset();
        fakePublisher.reset();
        Rows.across(() -> {
            delete(accountId);
            delete(otherAccountId);
        });
        Rows.across(() -> QuarkusTransaction.requiringNew().run(() -> entityManager
                .createNativeQuery("delete from app_user where id = :id")
                .setParameter("id", otherOwner).executeUpdate()));
    }

    @Test
    void publicationsOfTwoUsersInOneRunKeepTheirOwnFields() {
        UUID first = approved(accountId);
        UUID second = approved(otherAccountId);

        assertEquals(2, dispatcher.dispatchDue("log-test"));

        for (UUID publicationId : List.of(first, second)) {
            Line claimed = only(log.events("publication.claimed", "publicationId", publicationId));
            assertEquals("log-test", claimed.get("workerId"));
            assertEquals("publishing", claimed.get("job"));

            List<Line> steps = log.events("publication.step", "publicationId", publicationId);
            assertEquals(List.of("upload-media", "create-post", "reply-link"),
                    steps.stream().map(line -> line.get("step")).toList());
            for (Line step : steps) {
                assertEquals("INFO", step.level());
                assertEquals("DONE", step.get("outcome"));
                assertEquals("1", step.get("attempt"));
                assertEquals("X", step.get("network"));
                assertEquals(claimed.get("runId"), step.get("runId"));
                assertEquals((first.equals(publicationId) ? accountId : otherAccountId).toString(),
                        step.get("accountId"));
                assertEquals(ownerOf(publicationId.equals(first) ? accountId : otherAccountId), step.get("ownerId"));
                assertNotNull(step.get("durationMs"));
            }

            List<Line> statuses = log.events("publication.status", "publicationId", publicationId);
            assertEquals(Set.of(ownerOf(publicationId.equals(first) ? accountId : otherAccountId)),
                    statuses.stream().map(line -> line.get("ownerId")).collect(Collectors.toSet()));
            assertEquals(List.of("DRAFT>SCHEDULED", "SCHEDULED>APPROVED", "APPROVED>PUBLISHING", "PUBLISHING>PUBLISHED"),
                    statuses.stream().filter(line -> line.get("fromStatus") != null)
                            .map(line -> line.get("fromStatus") + ">" + line.get("toStatus")).toList());
        }
        Set<String> runs = log.events("publication.claimed").stream().map(line -> line.get("runId"))
                .collect(Collectors.toSet());
        assertEquals(1, runs.size());
        assertNull(MDC.get("publicationId"));
        assertNull(MDC.get("runId"));
    }

    @Test
    void retrySaysWhyAndWhenWithoutTheAnswerOfTheNetwork() {
        UUID publicationId = approved(accountId);
        fakePublisher.scriptFor(publicationId).failStepOnce(1, new StepResult.Retryable(
                "X API error (HTTP 503) at https://upload.example.test/signed/abc?sig=SECRET-1 {\"email\":\"owner@example.test\"}",
                Duration.ofHours(1)));

        dispatcher.dispatchDue("log-test");

        Line retry = only(log.events("publication.step", "outcome", "RETRYABLE"));
        assertEquals("WARN", retry.level());
        assertEquals("create-post", retry.get("step"));
        assertEquals(T0.plus(Duration.ofHours(1)).toString(), retry.get("nextAttemptAt"));
        assertEquals("X API error (HTTP 503) at https://upload.example.test/[redacted] [body left out]",
                retry.get("reason"));

        clock.advance(Duration.ofHours(2));
        dispatcher.dispatchDue("log-test");
        assertEquals("2", only(log.events("publication.step", "step", "create-post").stream()
                .filter(line -> "DONE".equals(line.get("outcome"))).toList()).get("attempt"));
        assertFalse(log.text().contains("SECRET-1"));
        assertFalse(log.text().contains("owner@example.test"));
    }

    @Test
    void finalFailureIsAnErrorOnTheStepAndOnThePublication() {
        UUID publicationId = approved(accountId);
        fakePublisher.scriptFor(publicationId).failStepAlways(0, new StepResult.Fatal("duplicate content"));

        dispatcher.dispatchDue("log-test");

        Line step = only(log.events("publication.step", "publicationId", publicationId));
        assertEquals("ERROR", step.level());
        assertEquals("FAILED", step.get("outcome"));
        Line status = only(log.events("publication.status", "toStatus", "FAILED"));
        assertEquals("ERROR", status.level());
        assertEquals("duplicate content", status.get("reason"));
        assertEquals(step.get("runId"), status.get("runId"));
    }

    @Test
    void changeThatIsRolledBackIsNotLogged() {
        UUID publicationId = UUID.randomUUID();

        assertThrows(IllegalStateException.class, () -> Rows.across(() -> QuarkusTransaction.requiringNew().run(() -> {
            publications.save(draft(publicationId, accountId));
            throw new IllegalStateException("rolls back");
        })));

        assertTrue(log.events("publication.status", "publicationId", publicationId).isEmpty());
    }

    private static Line only(List<Line> lines) {
        assertEquals(1, lines.size(), () -> "Expected one line, got " + lines);
        return lines.getFirst();
    }

    private UUID approved(UUID account) {
        return Rows.across(() -> storeApproved(account));
    }

    private UUID storeApproved(UUID account) {
        UUID id = UUID.randomUUID();
        Publication saved = publications.save(draft(id, account));
        saved = publications.save(saved.scheduledFor(T0, T0).transitionTo(PublicationStatus.SCHEDULED, T0));
        publications.save(saved.transitionTo(PublicationStatus.APPROVED, T0));
        return id;
    }

    private String ownerOf(UUID account) {
        return (account.equals(otherAccountId) ? otherOwner : Owners.admin()).toString();
    }

    private Publication draft(UUID id, UUID account) {
        return Publication.draft(id, UUID.fromString(ownerOf(account)), null, account, PublicationFormat.X_THREAD, false,
                List.of(new PublicationItem(UUID.randomUUID(), 0, "Title", "Hello log")), T0);
    }

    private UUID user() {
        UUID id = UUID.randomUUID();
        QuarkusTransaction.requiringNew().run(() -> entityManager.createNativeQuery("""
                insert into app_user (id, username, password_hash, totp_enabled, session_version, failed_attempts,
                    created_at, updated_at, instance_role, role_ceiling, status)
                values (:id, :username, '!', false, 1, 0, now(), now(), 'USER', 'APPROVER', 'ACTIVE')
                """)
                .setParameter("id", id)
                .setParameter("username", "log-" + id)
                .executeUpdate());
        return id;
    }

    private UUID account(UUID owner) {
        UUID id = UUID.randomUUID();
        accounts.save(new SocialAccount(id, owner, Network.X, "ext-" + id, "@log-" + id, "Log",
                AccountStatus.ACTIVE, T0, T0));
        return id;
    }

    private void delete(UUID account) {
        QuarkusTransaction.requiringNew().run(() -> {
            entityManager.createNativeQuery("delete from publication where account_id = :accountId")
                    .setParameter("accountId", account).executeUpdate();
            entityManager.createNativeQuery("delete from social_account where id = :accountId")
                    .setParameter("accountId", account).executeUpdate();
        });
    }
}
