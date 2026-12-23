package dev.omatheusmesmo.ahem.application.publishing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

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
import dev.omatheusmesmo.ahem.support.CollectorStubResource.Collector;
import dev.omatheusmesmo.ahem.support.FakePublisher;
import dev.omatheusmesmo.ahem.support.MutableClock;
import dev.omatheusmesmo.ahem.support.Owners;
import dev.omatheusmesmo.ahem.support.Rows;
import dev.omatheusmesmo.ahem.support.TracingProfile;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.restassured.path.json.JsonPath;

@QuarkusTest
@TestProfile(TracingProfile.class)
class PublishingTracingTest {

    private static final Instant T0 = Instant.parse("2026-12-20T12:00:00Z");

    Collector collector;

    @Inject
    PublicationDispatcher dispatcher;

    @Inject
    NetworkResilience resilience;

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

    private final UUID accountId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        dispatcher.resumeDispatching();
        resilience.resetAllCircuitBreakers();
        fakePublisher.reset();
        clock.fix(T0);
        Rows.across(() -> accounts.save(new SocialAccount(accountId, Owners.admin(), Network.X, "ext-" + accountId,
                "@trace-" + accountId, "Tracing Account", AccountStatus.ACTIVE, T0, T0)));
    }

    @AfterEach
    void tearDown() {
        resilience.resetAllCircuitBreakers();
        fakePublisher.reset();
        clock.reset();
        Rows.across(() -> QuarkusTransaction.requiringNew().run(() -> {
            entityManager.createNativeQuery("delete from publication where account_id = :accountId")
                    .setParameter("accountId", accountId).executeUpdate();
            entityManager.createNativeQuery("delete from social_account where id = :accountId")
                    .setParameter("accountId", accountId).executeUpdate();
        }));
    }

    @Test
    void everyStepIsASpanWithThePublicationAndItsLogLinesCarryTheTrace() {
        UUID publicationId = insertApproved();
        AtomicReference<String> traceId = new AtomicReference<>();
        String reason = "refused-" + UUID.randomUUID();
        fakePublisher.scriptFor(publicationId).intercept(0, context -> {
            traceId.set((String) MDC.get("traceId"));
            return new StepResult.Fatal(reason);
        });

        assertEquals(1, dispatcher.dispatchDue());

        String exported = collector.await(traceId.get(), "publication.step ", publicationId.toString(),
                "ahem.publication.step.outcome", "FAILED");
        assertFalse(exported.contains(reason));
        JsonPath line = TracingProfile.LOG.await("publication.step", "publicationId", publicationId.toString());
        assertEquals(traceId.get(), line.getString("mdc.traceId"));
        assertTrue(line.getString("mdc.spanId").length() == 16);
        assertNull(MDC.get("traceId"));
    }

    private UUID insertApproved() {
        UUID publicationId = UUID.randomUUID();
        Rows.across(() -> publications.save(Publication
                .draft(publicationId, Owners.admin(), null, accountId, PublicationFormat.X_THREAD,
                        false, List.of(new PublicationItem(UUID.randomUUID(), 0, "Title", "Body")), T0)
                .scheduledFor(T0, T0)
                .transitionTo(PublicationStatus.SCHEDULED, T0)
                .transitionTo(PublicationStatus.APPROVED, T0)));
        return publicationId;
    }
}
