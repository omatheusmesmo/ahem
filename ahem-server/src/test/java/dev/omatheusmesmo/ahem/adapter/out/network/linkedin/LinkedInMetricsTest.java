package dev.omatheusmesmo.ahem.adapter.out.network.linkedin;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.github.tomakehurst.wiremock.client.WireMock;

import dev.omatheusmesmo.ahem.application.metrics.MetricsCollectionJob;
import dev.omatheusmesmo.ahem.application.metrics.MetricsService;
import dev.omatheusmesmo.ahem.application.oauth.AccountService;
import dev.omatheusmesmo.ahem.application.port.CredentialVault;
import dev.omatheusmesmo.ahem.application.port.ManualTaskRepository;
import dev.omatheusmesmo.ahem.application.port.MetricSnapshotRepository;
import dev.omatheusmesmo.ahem.application.port.MetricsPort.CollectResult;
import dev.omatheusmesmo.ahem.application.port.PublicationRepository;
import dev.omatheusmesmo.ahem.application.port.SocialAccountRepository;
import dev.omatheusmesmo.ahem.application.task.ManualTasks;
import dev.omatheusmesmo.ahem.application.tenancy.AcrossOwners;
import dev.omatheusmesmo.ahem.domain.AccountStatus;
import dev.omatheusmesmo.ahem.domain.CredentialKind;
import dev.omatheusmesmo.ahem.domain.ManualTask;
import dev.omatheusmesmo.ahem.domain.ManualTaskStatus;
import dev.omatheusmesmo.ahem.domain.MetricSnapshot;
import dev.omatheusmesmo.ahem.domain.MetricSource;
import dev.omatheusmesmo.ahem.domain.MetricValues;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Publication;
import dev.omatheusmesmo.ahem.domain.PublicationFormat;
import dev.omatheusmesmo.ahem.domain.PublicationItem;
import dev.omatheusmesmo.ahem.domain.PublicationStatus;
import dev.omatheusmesmo.ahem.domain.Secret;
import dev.omatheusmesmo.ahem.domain.SocialAccount;
import dev.omatheusmesmo.ahem.support.MutableClock;
import dev.omatheusmesmo.ahem.support.OAuthTestResource;
import dev.omatheusmesmo.ahem.support.Owners;
import io.quarkiverse.wiremock.devservice.ConnectWireMock;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;

@AcrossOwners
@QuarkusTest
@QuarkusTestResource(OAuthTestResource.class)
@ConnectWireMock(restClient = "linkedin-api")
@TestProfile(LinkedInMetricsTest.LinkedInMetricsProfile.class)
class LinkedInMetricsTest {

    private static final Instant T0 = Instant.parse("2026-12-17T12:00:00Z");
    private static final String POSTING_SCOPES = "openid profile w_member_social";
    private static final String ANALYTICS_SCOPES = POSTING_SCOPES + " " + LinkedInOAuthProvider.ANALYTICS_SCOPE;

    WireMock wiremock;

    @Inject
    LinkedInMetrics linkedInMetrics;

    @Inject
    MetricsCollectionJob collectionJob;

    @Inject
    MetricsService metricsService;

    @Inject
    AccountService accountService;

    @Inject
    PublicationRepository publications;

    @Inject
    MetricSnapshotRepository snapshots;

    @Inject
    ManualTaskRepository manualTasks;

    @Inject
    SocialAccountRepository accounts;

    @Inject
    CredentialVault vault;

    @Inject
    MutableClock clock;

    @Inject
    EntityManager entityManager;

    private UUID accountId;

    @BeforeEach
    void setUp() {
        wiremock.resetMappings();
        wiremock.resetRequests();
        collectionJob.resetRetryState();
        clock.fix(T0);
    }

    @AfterEach
    void tearDown() {
        clock.reset();
        collectionJob.resetRetryState();
        if (accountId != null) {
            deleteAccountData(accountId);
            accountId = null;
        }
    }

    @Test
    void withoutAnalyticsScopeReturnsUnavailableZeroHttpCallsAndOpensManualTaskAt48hCheckpoint() {
        accountId = seedAccount(POSTING_SCOPES);
        Instant publishedAt = T0.minus(Duration.ofHours(48));
        String shareUrn = "urn:li:share:11111";
        String permalink = "https://www.linkedin.com/feed/update/" + shareUrn;
        Publication pub = seedLinkedInPost(accountId, shareUrn, permalink, PublicationFormat.LINKEDIN_DOCUMENT,
                publishedAt);

        CollectResult direct = linkedInMetrics.collect(pub);
        CollectResult.Unavailable unavailable = assertInstanceOf(CollectResult.Unavailable.class, direct);
        assertEquals(LinkedInMetrics.PERMISSION_NOT_GRANTED, unavailable.reason());
        wiremock.verify(0, anyRequestedFor(anyUrl()));

        assertEquals(1, collectionJob.collectDue());
        wiremock.verify(0, anyRequestedFor(anyUrl()));

        List<MetricSnapshot> stored = snapshots.findByPublication(Owners.admin(), pub.id());
        assertEquals(1, stored.size());
        assertEquals(MetricSource.UNAVAILABLE, stored.getFirst().source());
        assertEquals(LinkedInMetrics.PERMISSION_NOT_GRANTED, stored.getFirst().note());

        ManualTask task = manualTasks.findByPublicationAndKind(Owners.admin(), pub.id(), ManualTasks.LINKEDIN_METRICS_KIND)
                .orElseThrow();
        assertEquals(ManualTaskStatus.OPEN, task.status());
        assertEquals(ManualTasks.LINKEDIN_METRICS_TITLE, task.title());
        assertEquals(permalink, task.link());
        assertTrue(task.instructions().contains("impressions"));
        assertTrue(task.instructions().contains("saves"));
        assertTrue(task.instructions().contains("profileVisits"));
    }

    @Test
    void withScopeCollectsShareUrnMetricsAndAssertsExactRestliUrls() {
        accountId = seedAccount(ANALYTICS_SCOPES);
        String shareUrn = "urn:li:share:7284910234567890123";
        String encodedEntity = "(share:urn%3Ali%3Ashare%3A7284910234567890123)";
        Publication pub = seedLinkedInPost(accountId, shareUrn, "https://www.linkedin.com/feed/update/" + shareUrn,
                PublicationFormat.LINKEDIN_DOCUMENT, T0.minus(Duration.ofHours(48)));

        stubMetric(encodedEntity, "IMPRESSION", 1500L);
        stubMetric(encodedEntity, "MEMBERS_REACHED", 980L);
        stubMetric(encodedEntity, "REACTION", 64L);
        stubMetric(encodedEntity, "COMMENT", 12L);
        stubMetric(encodedEntity, "RESHARE", 9L);
        stubMetric(encodedEntity, "POST_SAVE", 27L);
        stubMetric(encodedEntity, "POST_SEND", 5L);
        stubMetric(encodedEntity, "LINK_CLICKS", 18L);
        stubMetric(encodedEntity, "FOLLOWER_GAINED_FROM_CONTENT", 11L);
        stubMetric(encodedEntity, "PROFILE_VIEW_FROM_CONTENT", 33L);

        CollectResult result = linkedInMetrics.collect(pub);
        CollectResult.Collected collected = assertInstanceOf(CollectResult.Collected.class, result);
        MetricValues values = collected.values();

        assertEquals(1500L, values.impressions());
        assertEquals(64L, values.likes());
        assertEquals(12L, values.comments());
        assertEquals(9L, values.reposts());
        assertEquals(27L, values.saves());
        assertEquals(33L, values.profileVisits());
        assertEquals(11L, values.follows());
        assertEquals(18L, values.linkClicks());
        assertNull(values.videoViews());
        assertNull(values.avgWatchSeconds());
        assertNotNull(collected.note());
        assertTrue(collected.note().contains("members_reached=980"));
        assertTrue(collected.note().contains("post_send=5"));

        verifyExactRestliRequest(encodedEntity, "IMPRESSION");
        verifyExactRestliRequest(encodedEntity, "MEMBERS_REACHED");
        verifyExactRestliRequest(encodedEntity, "REACTION");
        verifyExactRestliRequest(encodedEntity, "COMMENT");
        verifyExactRestliRequest(encodedEntity, "RESHARE");
        verifyExactRestliRequest(encodedEntity, "POST_SAVE");
        verifyExactRestliRequest(encodedEntity, "POST_SEND");
        verifyExactRestliRequest(encodedEntity, "LINK_CLICKS");
        verifyExactRestliRequest(encodedEntity, "FOLLOWER_GAINED_FROM_CONTENT");
        verifyExactRestliRequest(encodedEntity, "PROFILE_VIEW_FROM_CONTENT");
    }

    @Test
    void withScopeCollectsUgcPostUrnWithExactUgcEntityEncoding() {
        accountId = seedAccount(ANALYTICS_SCOPES);
        String ugcUrn = "urn:li:ugcPost:9876543210";
        String encodedEntity = "(ugc:urn%3Ali%3AugcPost%3A9876543210)";
        Publication pub = seedLinkedInPost(accountId, ugcUrn, "https://www.linkedin.com/feed/update/" + ugcUrn,
                PublicationFormat.LINKEDIN_VIDEO, T0.minus(Duration.ofHours(48)));

        stubMetric(encodedEntity, "IMPRESSION", 2400L);
        stubMetric(encodedEntity, "MEMBERS_REACHED", 1700L);
        stubMetric(encodedEntity, "REACTION", 80L);
        stubMetric(encodedEntity, "COMMENT", 15L);
        stubMetric(encodedEntity, "RESHARE", 6L);
        stubMetric(encodedEntity, "POST_SAVE", 40L);
        stubMetric(encodedEntity, "POST_SEND", 3L);
        stubMetric(encodedEntity, "LINK_CLICKS", 7L);
        stubMetric(encodedEntity, "FOLLOWER_GAINED_FROM_CONTENT", 19L);
        stubMetric(encodedEntity, "PROFILE_VIEW_FROM_CONTENT", 45L);

        CollectResult.Collected collected = assertInstanceOf(CollectResult.Collected.class,
                linkedInMetrics.collect(pub));
        assertEquals(2400L, collected.values().impressions());
        assertEquals(80L, collected.values().likes());
        assertEquals(40L, collected.values().saves());
        assertNull(collected.values().videoViews());
        assertNull(collected.values().avgWatchSeconds());

        verifyExactRestliRequest(encodedEntity, "IMPRESSION");
        verifyExactRestliRequest(encodedEntity, "POST_SAVE");
    }

    @Test
    void forbidden403DowngradesToUnavailableOpensManualTaskAndManualEntryClosesIt() {
        accountId = seedAccount(ANALYTICS_SCOPES);
        String shareUrn = "urn:li:share:4030001";
        String permalink = "https://www.linkedin.com/feed/update/" + shareUrn;
        String encodedEntity = "(share:urn%3Ali%3Ashare%3A4030001)";
        Publication pub = seedLinkedInPost(accountId, shareUrn, permalink, PublicationFormat.LINKEDIN_DOCUMENT,
                T0.minus(Duration.ofHours(48)));

        wiremock.register(get(urlEqualTo(restliPath(encodedEntity, "IMPRESSION")))
                .willReturn(aResponse().withStatus(403).withHeader("Content-Type", "application/json")
                        .withBody("{\"message\":\"Not enough permissions to access memberCreatorPostAnalytics\"}")));

        assertEquals(1, collectionJob.collectDue());

        List<MetricSnapshot> stored = snapshots.findByPublication(Owners.admin(), pub.id());
        assertEquals(1, stored.size());
        assertEquals(MetricSource.UNAVAILABLE, stored.getFirst().source());
        assertTrue(stored.getFirst().note().contains("HTTP 403"));

        ManualTask opened = manualTasks.findByPublicationAndKind(Owners.admin(), pub.id(), ManualTasks.LINKEDIN_METRICS_KIND)
                .orElseThrow();
        assertEquals(ManualTaskStatus.OPEN, opened.status());
        assertEquals(permalink, opened.link());

        metricsService.saveManual(Owners.admin(), pub.id(), 48,
                new MetricValues(1100L, 40L, 6L, 3L, 15L, 20L, 5L, 4L, null, null),
                "Copied from LinkedIn post analytics");

        ManualTask closed = manualTasks.findByPublicationAndKind(Owners.admin(), pub.id(), ManualTasks.LINKEDIN_METRICS_KIND)
                .orElseThrow();
        assertEquals(ManualTaskStatus.DONE, closed.status());
        assertNotNull(closed.completedAt());
    }

    @Test
    void disconnectPurgesApiSnapshotsAndKeepsManualSnapshots() {
        accountId = seedAccount(ANALYTICS_SCOPES);
        String shareUrn = "urn:li:share:99991";
        Publication pub = seedLinkedInPost(accountId, shareUrn, "https://www.linkedin.com/feed/update/" + shareUrn,
                PublicationFormat.LINKEDIN_DOCUMENT, T0.minus(Duration.ofHours(48)));

        snapshots.save(Owners.admin(), new MetricSnapshot(
                UUID.randomUUID(), pub.id(), T0, 48,
                new MetricValues(900L, 20L, 3L, 2L, 8L, 10L, 4L, 5L, null, null),
                MetricSource.API, null));
        snapshots.save(Owners.admin(), new MetricSnapshot(
                UUID.randomUUID(), pub.id(), T0.plusSeconds(60), 48,
                new MetricValues(950L, 22L, 4L, 2L, 9L, 11L, 4L, 5L, null, null),
                MetricSource.MANUAL, "entered manually"));

        int purged = snapshots.deleteNonManualByAccountAcrossOwners(accountId);
        assertEquals(1, purged);

        List<MetricSnapshot> remaining = snapshots.findByPublication(Owners.admin(), pub.id());
        assertEquals(1, remaining.size());
        assertEquals(MetricSource.MANUAL, remaining.getFirst().source());
        assertEquals(950L, remaining.getFirst().values().impressions());

        QuarkusTransaction.requiringNew().run(() -> {
            entityManager.createNativeQuery("delete from metric_snapshot where publication_id = :pubId")
                    .setParameter("pubId", pub.id()).executeUpdate();
            entityManager.createNativeQuery("delete from publication where id = :pubId")
                    .setParameter("pubId", pub.id()).executeUpdate();
        });
        assertTrue(accountService.delete(Owners.admin(), accountId));
        UUID deletedId = accountId;
        accountId = null;
        assertTrue(accounts.findById(Owners.admin(), deletedId).isEmpty());
    }

    private void stubMetric(String encodedEntity, String queryType, long count) {
        wiremock.register(get(urlEqualTo(restliPath(encodedEntity, queryType)))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("{\"elements\":[{\"count\":" + count + "}]}")));
    }

    private void verifyExactRestliRequest(String encodedEntity, String queryType) {
        wiremock.verify(1, getRequestedFor(urlEqualTo(restliPath(encodedEntity, queryType)))
                .withHeader("Authorization", equalTo("Bearer li-analytics-access"))
                .withHeader("LinkedIn-Version", equalTo("202611"))
                .withHeader("X-Restli-Protocol-Version", equalTo("2.0.0")));
    }

    private static String restliPath(String encodedEntity, String queryType) {
        return "/rest/memberCreatorPostAnalytics?q=entity&entity=" + encodedEntity
                + "&queryType=" + queryType + "&aggregation=TOTAL";
    }

    private UUID seedAccount(String scopes) {
        UUID id = UUID.randomUUID();
        accounts.save(new SocialAccount(id, Owners.admin(), Network.LINKEDIN, "urn:li:person:li-metrics-" + id, "Matheus",
                "Matheus", AccountStatus.ACTIVE, T0, T0, scopes));
        vault.store(id, CredentialKind.ACCESS_TOKEN, Secret.of("li-analytics-access"), T0.plus(Duration.ofDays(55)));
        return id;
    }

    private Publication seedLinkedInPost(UUID accId, String postUrn, String permalink, PublicationFormat format,
            Instant publishedAt) {
        UUID pubId = UUID.randomUUID();
        Publication pub = Publication.draft(pubId, Owners.admin(), null, accId, format, false,
                List.of(new PublicationItem(UUID.randomUUID(), 0, "Carousel", "Body")),
                publishedAt.minusSeconds(60))
                .scheduledFor(publishedAt, publishedAt.minusSeconds(60))
                .transitionTo(PublicationStatus.SCHEDULED, publishedAt.minusSeconds(30))
                .transitionTo(PublicationStatus.APPROVED, publishedAt.minusSeconds(10))
                .transitionTo(PublicationStatus.PUBLISHING, publishedAt.minusSeconds(5))
                .published(postUrn, permalink, publishedAt);
        return publications.save(pub);
    }

    private void deleteAccountData(UUID id) {
        QuarkusTransaction.requiringNew().run(() -> {
            entityManager.createNativeQuery("delete from publication where account_id = :id")
                    .setParameter("id", id).executeUpdate();
            entityManager.createNativeQuery("delete from credential where account_id = :id")
                    .setParameter("id", id).executeUpdate();
            entityManager.createNativeQuery("delete from social_account where id = :id")
                    .setParameter("id", id).executeUpdate();
        });
    }

    public static final class LinkedInMetricsProfile implements QuarkusTestProfile {

        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of(
                    "quarkus.arc.exclude-types",
                    "dev.omatheusmesmo.ahem.support.FakeMetricsPort,dev.omatheusmesmo.ahem.adapter.out.network.x.XOAuthProvider,dev.omatheusmesmo.ahem.adapter.out.network.x.XPublisher,dev.omatheusmesmo.ahem.adapter.out.network.x.XMetrics,dev.omatheusmesmo.ahem.adapter.out.network.linkedin.LinkedInOAuthProvider,dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramOAuthProvider,dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramAccountHealthEnricher,dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramCarouselPublisher,dev.omatheusmesmo.ahem.adapter.out.network.youtube.YouTubeOAuthProvider,dev.omatheusmesmo.ahem.adapter.out.network.youtube.YouTubePublisher,dev.omatheusmesmo.ahem.adapter.out.network.youtube.YouTubeAccountHealthEnricher,dev.omatheusmesmo.ahem.adapter.out.network.youtube.YouTubeMetrics,dev.omatheusmesmo.ahem.adapter.out.network.youtube.YouTubeMetricsReconfirmationJob",
                    "ahem.metrics.collect-after", "48h",
                    "ahem.metrics.extra-checkpoints", "",
                    "ahem.networks.linkedin.enabled", "true",
                    "ahem.networks.linkedin.client-id", "fake-li-client",
                    "ahem.networks.linkedin.client-secret", "fake-li-secret",
                    "ahem.networks.linkedin.analytics.client-id", "fake-li-analytics-client",
                    "ahem.networks.linkedin.analytics.client-secret", "fake-li-analytics-secret");
        }
    }
}
