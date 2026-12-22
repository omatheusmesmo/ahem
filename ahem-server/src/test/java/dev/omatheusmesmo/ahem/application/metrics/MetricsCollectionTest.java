package dev.omatheusmesmo.ahem.application.metrics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.application.port.MetricSnapshotRepository;
import dev.omatheusmesmo.ahem.application.port.MetricsPort.CollectResult;
import dev.omatheusmesmo.ahem.application.port.PublicationRepository;
import dev.omatheusmesmo.ahem.application.port.SocialAccountRepository;
import dev.omatheusmesmo.ahem.domain.AccountStatus;
import dev.omatheusmesmo.ahem.domain.MetricSnapshot;
import dev.omatheusmesmo.ahem.domain.MetricSource;
import dev.omatheusmesmo.ahem.domain.MetricValues;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Publication;
import dev.omatheusmesmo.ahem.domain.PublicationFormat;
import dev.omatheusmesmo.ahem.domain.PublicationItem;
import dev.omatheusmesmo.ahem.domain.PublicationStatus;
import dev.omatheusmesmo.ahem.domain.SocialAccount;
import dev.omatheusmesmo.ahem.support.FakeMetricsPort;
import dev.omatheusmesmo.ahem.support.MutableClock;
import dev.omatheusmesmo.ahem.support.Owners;
import dev.omatheusmesmo.ahem.support.Rows;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;

@QuarkusTest
@TestProfile(MetricsCollectionTest.MetricsTestProfile.class)
class MetricsCollectionTest {

    private static final Instant PUBLISHED_AT = Instant.parse("2026-12-01T10:00:00Z");

    @Inject
    MetricsCollectionJob collectionJob;

    @Inject
    MetricSnapshotRepository snapshots;

    @Inject
    PublicationRepository publications;

    @Inject
    SocialAccountRepository accounts;

    @Inject
    FakeMetricsPort fakeMetrics;

    @Inject
    MutableClock clock;

    @Inject
    EntityManager entityManager;

    private UUID accountId;

    @BeforeEach
    void setUp() {
        fakeMetrics.reset();
        collectionJob.resetRetryState();
        clock.fix(PUBLISHED_AT);
        accountId = insertAccount(Network.X);
    }

    @AfterEach
    void tearDown() {
        clock.reset();
        fakeMetrics.reset();
        collectionJob.resetRetryState();
        if (accountId != null) {
            deleteAccountData(accountId);
        }
    }

    @Test
    void collectsOnlyAtCheckpointAndOncePerCheckpoint() {
        UUID pubId = insertPublished(accountId, Network.X, PublicationFormat.X_THREAD, PUBLISHED_AT);
        MetricValues values = new MetricValues(1200L, 45L, 5L, 7L, 18L, null, null, 12L, null, null);
        fakeMetrics.returnValues(pubId, values);

        clock.fix(PUBLISHED_AT.plus(Duration.ofHours(48)).minusSeconds(1));
        assertEquals(0, collectionJob.collectDue());
        assertEquals(0, fakeMetrics.callsFor(pubId));
        assertTrue(Rows.across(() -> snapshots.findByPublication(Owners.admin(), pubId)).isEmpty());

        clock.fix(PUBLISHED_AT.plus(Duration.ofHours(48)));
        assertEquals(1, collectionJob.collectDue());
        assertEquals(1, fakeMetrics.callsFor(pubId));

        List<MetricSnapshot> stored = Rows.across(() -> snapshots.findByPublication(Owners.admin(), pubId));
        assertEquals(1, stored.size());
        assertEquals(48, stored.getFirst().hoursAfterPublish());
        assertEquals(MetricSource.API, stored.getFirst().source());
        assertEquals(1200L, stored.getFirst().values().impressions());
        assertEquals(18L, stored.getFirst().values().saves());

        clock.advance(Duration.ofMinutes(30));
        assertEquals(0, collectionJob.collectDue());
        assertEquals(1, fakeMetrics.callsFor(pubId));
    }

    @Test
    void unavailableProducesNotedSnapshotAndIsNotRetried() {
        UUID pubId = insertPublished(accountId, Network.X, PublicationFormat.X_THREAD, PUBLISHED_AT);
        fakeMetrics.returnUnavailable(pubId, "Post metrics expired");

        clock.fix(PUBLISHED_AT.plus(Duration.ofHours(48)));
        assertEquals(1, collectionJob.collectDue());
        assertEquals(1, fakeMetrics.callsFor(pubId));

        List<MetricSnapshot> stored = Rows.across(() -> snapshots.findByPublication(Owners.admin(), pubId));
        assertEquals(1, stored.size());
        assertEquals(MetricSource.UNAVAILABLE, stored.getFirst().source());
        assertEquals("Post metrics expired", stored.getFirst().note());

        clock.advance(Duration.ofHours(5));
        assertEquals(0, collectionJob.collectDue());
        assertEquals(1, fakeMetrics.callsFor(pubId));
    }

    @Test
    void retryableUsesBackoffBeforeCollectingAgain() {
        UUID pubId = insertPublished(accountId, Network.X, PublicationFormat.X_THREAD, PUBLISHED_AT);
        AtomicInteger attempt = new AtomicInteger();
        MetricValues recovered = new MetricValues(900L, 30L, 2L, 1L, 9L, null, null, null, null, null);
        fakeMetrics.scriptFor(pubId, pub -> {
            if (attempt.incrementAndGet() == 1) {
                return new CollectResult.Retryable("Rate limited");
            }
            return new CollectResult.Collected(recovered);
        });

        clock.fix(PUBLISHED_AT.plus(Duration.ofHours(48)));
        assertEquals(0, collectionJob.collectDue());
        assertEquals(1, fakeMetrics.callsFor(pubId));
        assertTrue(Rows.across(() -> snapshots.findByPublication(Owners.admin(), pubId)).isEmpty());

        clock.advance(Duration.ofMinutes(14));
        assertEquals(0, collectionJob.collectDue());
        assertEquals(1, fakeMetrics.callsFor(pubId));

        clock.advance(Duration.ofMinutes(1));
        assertEquals(1, collectionJob.collectDue());
        assertEquals(2, fakeMetrics.callsFor(pubId));

        List<MetricSnapshot> stored = Rows.across(() -> snapshots.findByPublication(Owners.admin(), pubId));
        assertEquals(1, stored.size());
        assertEquals(MetricSource.API, stored.getFirst().source());
        assertEquals(900L, stored.getFirst().values().impressions());
    }

    @Test
    void purgeDeletesNonManualSnapshotsAndKeepsManualOnes() {
        UUID pubId = insertPublished(accountId, Network.X, PublicationFormat.X_THREAD, PUBLISHED_AT);
        Rows.across(() -> snapshots.save(Owners.admin(), new MetricSnapshot(
                UUID.randomUUID(), pubId, PUBLISHED_AT.plus(Duration.ofHours(48)), 48,
                new MetricValues(1000L, 10L, null, null, null, null, null, null, null, null),
                MetricSource.API, null)));
        Rows.across(() -> snapshots.save(Owners.admin(), new MetricSnapshot(
                UUID.randomUUID(), pubId, PUBLISHED_AT.plus(Duration.ofHours(24)), 24,
                MetricValues.empty(), MetricSource.UNAVAILABLE, "Unavailable")));
        Rows.across(() -> snapshots.save(Owners.admin(), new MetricSnapshot(
                UUID.randomUUID(), pubId, PUBLISHED_AT.plus(Duration.ofHours(49)), 48,
                new MetricValues(null, null, null, null, 25L, null, null, null, null, new BigDecimal("12.50")),
                MetricSource.MANUAL, "entered by hand")));

        int deleted = snapshots.deleteNonManualByAccountAcrossOwners(accountId);
        assertEquals(2, deleted);

        List<MetricSnapshot> remaining = Rows.across(() -> snapshots.findByPublication(Owners.admin(), pubId));
        assertEquals(1, remaining.size());
        assertEquals(MetricSource.MANUAL, remaining.getFirst().source());
        assertEquals(25L, remaining.getFirst().values().saves());
        assertEquals("entered by hand", remaining.getFirst().note());
    }

    private UUID insertAccount(Network network) {
        UUID id = UUID.randomUUID();
        Rows.across(() -> accounts
                .save(new SocialAccount(id, Owners.admin(), network, "metrics-" + id, "@metrics-" + id, "Metrics Test",
                        AccountStatus.ACTIVE, PUBLISHED_AT, PUBLISHED_AT)));
        return id;
    }

    private UUID insertPublished(UUID accId, Network network, PublicationFormat format, Instant publishedAt) {
        UUID pubId = UUID.randomUUID();
        Publication draft = Publication.draft(pubId, Owners.admin(), null, accId, format, false,
                List.of(new PublicationItem(UUID.randomUUID(), 0, "Title", "Body")), publishedAt.minusSeconds(60));
        Publication published = draft.scheduledFor(publishedAt, publishedAt.minusSeconds(60))
                .transitionTo(PublicationStatus.SCHEDULED, publishedAt.minusSeconds(30))
                .transitionTo(PublicationStatus.APPROVED, publishedAt.minusSeconds(10))
                .transitionTo(PublicationStatus.PUBLISHING, publishedAt.minusSeconds(5))
                .published("ext-" + pubId, "https://x.test/status/" + pubId, publishedAt);
        Rows.across(() -> publications.save(published));
        return pubId;
    }

    private void deleteAccountData(UUID accId) {
        Rows.across(() -> QuarkusTransaction.requiringNew().run(() -> {
            entityManager.createNativeQuery("delete from publication where account_id = :accountId")
                    .setParameter("accountId", accId).executeUpdate();
            entityManager.createNativeQuery("delete from social_account where id = :accountId")
                    .setParameter("accountId", accId).executeUpdate();
        }));
    }

    public static final class MetricsTestProfile implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of(
                    "ahem.metrics.collect-after", "48h",
                    "ahem.metrics.extra-checkpoints", "",
                    "ahem.metrics.retry-base-backoff", "15m",
                    "ahem.metrics.retry-max-backoff", "2h",
                    "ahem.metrics.poll-interval", "1h");
        }
    }
}
