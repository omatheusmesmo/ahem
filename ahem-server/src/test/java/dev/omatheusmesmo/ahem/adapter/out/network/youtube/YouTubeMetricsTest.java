package dev.omatheusmesmo.ahem.adapter.out.network.youtube;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.github.tomakehurst.wiremock.client.WireMock;

import dev.omatheusmesmo.ahem.adapter.out.network.youtube.YouTubeMetricsReconfirmationJob.ReconfirmationResult;
import dev.omatheusmesmo.ahem.application.network.youtube.YouTubeQuotaBucket;
import dev.omatheusmesmo.ahem.application.network.youtube.YouTubeQuotaClock;
import dev.omatheusmesmo.ahem.application.port.CredentialVault;
import dev.omatheusmesmo.ahem.application.port.MetricSnapshotRepository;
import dev.omatheusmesmo.ahem.application.port.MetricsPort.CollectResult;
import dev.omatheusmesmo.ahem.application.port.PublicationRepository;
import dev.omatheusmesmo.ahem.application.port.SocialAccountRepository;
import dev.omatheusmesmo.ahem.application.port.YouTubeQuotaRepository;
import dev.omatheusmesmo.ahem.application.tenancy.AcrossOwners;
import dev.omatheusmesmo.ahem.domain.AccountStatus;
import dev.omatheusmesmo.ahem.domain.CredentialKind;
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
@ConnectWireMock(restClient = "google-oauth")
@ConnectWireMock(restClient = "youtube-api")
@ConnectWireMock(restClient = "youtube-analytics-api")
@TestProfile(YouTubeMetricsTest.YouTubeMetricsProfile.class)
class YouTubeMetricsTest {

    private static final Instant T0 = Instant.parse("2026-12-17T18:00:00Z");
    private static final String BASIC_SCOPES = "https://www.googleapis.com/auth/youtube.upload "
            + "https://www.googleapis.com/auth/youtube.readonly";
    private static final String ANALYTICS_SCOPES = BASIC_SCOPES + " " + YouTubeOAuthProvider.ANALYTICS_SCOPE;

    WireMock wiremock;

    @Inject
    YouTubeMetrics youtubeMetrics;

    @Inject
    YouTubeMetricsReconfirmationJob reconfirmationJob;

    @Inject
    PublicationRepository publications;

    @Inject
    MetricSnapshotRepository snapshots;

    @Inject
    SocialAccountRepository accounts;

    @Inject
    CredentialVault vault;

    @Inject
    YouTubeQuotaRepository quota;

    @Inject
    MutableClock clock;

    @Inject
    EntityManager entityManager;

    private UUID accountId;

    @BeforeEach
    void setUp() {
        wiremock.resetMappings();
        wiremock.resetRequests();
        clock.fix(T0);
    }

    @AfterEach
    void tearDown() {
        clock.reset();
        if (accountId != null) {
            deleteAccountData(accountId);
            accountId = null;
        }
    }

    @Test
    void collectsBasicStatisticsWithoutAnalyticsScopeAndRecordsQuota() {
        accountId = seedAccount(BASIC_SCOPES);
        Publication pub = seedVideo(accountId, "yt-basic-1", PublicationFormat.YOUTUBE_SHORT,
                T0.minus(Duration.ofDays(2)));
        stubVideoStats("yt-basic-1", "public", "4200", "310", "25");

        CollectResult result = youtubeMetrics.collect(pub);
        CollectResult.Collected collected = assertInstanceOf(CollectResult.Collected.class, result);
        MetricValues values = collected.values();

        assertNull(values.impressions());
        assertEquals(4200L, values.videoViews());
        assertEquals(310L, values.likes());
        assertEquals(25L, values.comments());
        assertNull(values.reposts());
        assertNull(values.follows());
        assertNull(values.avgWatchSeconds());
        assertNotNull(collected.note());
        assertTrue(collected.note().contains("yt-analytics.readonly"));
        assertTrue(collected.note().toLowerCase().contains("impressions"));

        wiremock.verify(0, getRequestedFor(urlPathEqualTo("/v2/reports")));
        LocalDate today = YouTubeQuotaClock.quotaDate(T0);
        assertEquals(1, quota.usageForAcrossOwners(accountId, today, YouTubeQuotaBucket.GENERAL));
    }

    @Test
    void collectsExtendedMetricsWhenAnalyticsScopeGranted() {
        accountId = seedAccount(ANALYTICS_SCOPES);
        Publication pub = seedVideo(accountId, "yt-analytics-1", PublicationFormat.YOUTUBE_VIDEO,
                T0.minus(Duration.ofDays(3)));
        stubVideoStats("yt-analytics-1", "public", "9800", "520", "41");
        wiremock.register(get(urlPathEqualTo("/v2/reports"))
                .withQueryParam("ids", equalTo("channel==MINE"))
                .withQueryParam("filters", equalTo("video==yt-analytics-1"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("""
                                {
                                  "columnHeaders": [
                                    {"name": "views", "columnType": "METRIC", "dataType": "INTEGER"},
                                    {"name": "averageViewDuration", "columnType": "METRIC", "dataType": "FLOAT"},
                                    {"name": "likes", "columnType": "METRIC", "dataType": "INTEGER"},
                                    {"name": "comments", "columnType": "METRIC", "dataType": "INTEGER"},
                                    {"name": "shares", "columnType": "METRIC", "dataType": "INTEGER"},
                                    {"name": "subscribersGained", "columnType": "METRIC", "dataType": "INTEGER"}
                                  ],
                                  "rows": [
                                    [9800, 128.5, 520, 41, 33, 17]
                                  ]
                                }
                                """)));

        CollectResult result = youtubeMetrics.collect(pub);
        CollectResult.Collected collected = assertInstanceOf(CollectResult.Collected.class, result);
        MetricValues values = collected.values();

        assertNull(values.impressions());
        assertEquals(9800L, values.videoViews());
        assertEquals(520L, values.likes());
        assertEquals(41L, values.comments());
        assertEquals(33L, values.reposts());
        assertEquals(17L, values.follows());
        assertEquals(new BigDecimal("128.50"), values.avgWatchSeconds());
        assertNotNull(collected.note());
        assertTrue(collected.note().toLowerCase().contains("impressions"));
    }

    @Test
    void deletedAndPrivateVideosReturnUnavailableWithClearNote() {
        accountId = seedAccount(BASIC_SCOPES);
        Publication deleted = seedVideo(accountId, "yt-deleted", PublicationFormat.YOUTUBE_VIDEO,
                T0.minus(Duration.ofDays(2)));
        Publication privateVideo = seedVideo(accountId, "yt-private", PublicationFormat.YOUTUBE_SHORT,
                T0.minus(Duration.ofDays(2)));

        wiremock.register(get(urlPathEqualTo("/youtube/v3/videos"))
                .withQueryParam("id", equalTo("yt-deleted"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("{\"items\":[]}")));
        stubVideoStats("yt-private", "private", "10", "1", "0");

        CollectResult.Unavailable deletedResult = assertInstanceOf(
                CollectResult.Unavailable.class, youtubeMetrics.collect(deleted));
        assertTrue(deletedResult.reason().toLowerCase().contains("deleted"));

        CollectResult.Unavailable privateResult = assertInstanceOf(
                CollectResult.Unavailable.class, youtubeMetrics.collect(privateVideo));
        assertTrue(privateResult.reason().toLowerCase().contains("private"));
    }

    @Test
    void reconfirmationJobKeepsExistingVideoAndPurgesDeletedOrRevokedSnapshots() {
        accountId = seedAccount(BASIC_SCOPES);
        Instant oldCapture = T0.minus(Duration.ofDays(35));
        Publication kept = seedVideo(accountId, "yt-kept", PublicationFormat.YOUTUBE_VIDEO,
                oldCapture.minus(Duration.ofDays(2)));
        Publication deleted = seedVideo(accountId, "yt-gone", PublicationFormat.YOUTUBE_SHORT,
                oldCapture.minus(Duration.ofDays(2)));

        UUID keptApiId = saveSnapshot(kept.id(), oldCapture, MetricSource.API);
        saveSnapshot(deleted.id(), oldCapture, MetricSource.API);
        saveSnapshot(deleted.id(), oldCapture, MetricSource.MANUAL);

        stubVideoStats("yt-kept", "public", "100", "5", "1");
        wiremock.register(get(urlPathEqualTo("/youtube/v3/videos"))
                .withQueryParam("id", equalTo("yt-gone"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("{\"items\":[]}")));

        ReconfirmationResult firstRun = reconfirmationJob.reconfirmStaleSnapshots();
        assertEquals(1, firstRun.reconfirmed());
        assertEquals(1, firstRun.purged());

        List<MetricSnapshot> remainingDeleted = snapshots.findByPublication(Owners.admin(), deleted.id());
        assertEquals(1, remainingDeleted.size());
        assertEquals(MetricSource.MANUAL, remainingDeleted.getFirst().source());
        assertEquals(1, snapshots.findByPublication(Owners.admin(), kept.id()).size());

        QuarkusTransaction.requiringNew().run(() -> entityManager.createNativeQuery(
                "update metric_snapshot set reconfirmed_at = :old where id = :id")
                .setParameter("old", Timestamp.from(oldCapture))
                .setParameter("id", keptApiId)
                .executeUpdate());

        wiremock.resetMappings();
        wiremock.register(get(urlPathEqualTo("/youtube/v3/videos"))
                .willReturn(aResponse().withStatus(401).withHeader("Content-Type", "application/json")
                        .withBody("{\"error\":{\"errors\":[{\"reason\":\"authError\"}]}}")));
        wiremock.register(post(urlPathEqualTo("/token"))
                .willReturn(aResponse().withStatus(400).withHeader("Content-Type", "application/json")
                        .withBody("{\"error\":\"invalid_grant\"}")));

        ReconfirmationResult revokedRun = reconfirmationJob.reconfirmStaleSnapshots();
        assertEquals(0, revokedRun.reconfirmed());
        assertEquals(1, revokedRun.purged());
        assertTrue(snapshots.findByPublication(Owners.admin(), kept.id()).isEmpty());
    }

    private void stubVideoStats(String videoId, String privacy, String views, String likes, String comments) {
        wiremock.register(get(urlPathEqualTo("/youtube/v3/videos"))
                .withQueryParam("id", equalTo(videoId))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("{\"items\":[{\"id\":\"" + videoId
                                + "\",\"status\":{\"privacyStatus\":\"" + privacy
                                + "\"},\"statistics\":{\"viewCount\":\"" + views
                                + "\",\"likeCount\":\"" + likes
                                + "\",\"commentCount\":\"" + comments + "\"}}]}")));
    }

    private UUID saveSnapshot(UUID publicationId, Instant capturedAt, MetricSource source) {
        UUID id = UUID.randomUUID();
        snapshots.save(Owners.admin(), new MetricSnapshot(
                id,
                publicationId,
                capturedAt,
                48,
                new MetricValues(null, 5L, 1L, null, null, null, null, null, 100L, null),
                source,
                null));
        return id;
    }

    private UUID seedAccount(String scopes) {
        UUID id = UUID.randomUUID();
        accounts.save(new SocialAccount(id, Owners.admin(), Network.YOUTUBE, "UC_metrics_" + id, "@ytmetrics", "YT Metrics",
                AccountStatus.ACTIVE, T0, T0, scopes));
        vault.store(id, CredentialKind.ACCESS_TOKEN, Secret.of("yt-metrics-access"), T0.plus(Duration.ofHours(1)));
        vault.store(id, CredentialKind.REFRESH_TOKEN, Secret.of("yt-metrics-refresh"), null);
        return id;
    }

    private Publication seedVideo(UUID accId, String videoId, PublicationFormat format, Instant publishedAt) {
        UUID pubId = UUID.randomUUID();
        Publication pub = Publication.draft(pubId, Owners.admin(), null, accId, format, false,
                List.of(new PublicationItem(UUID.randomUUID(), 0, "Title", "Description")),
                publishedAt.minusSeconds(60))
                .scheduledFor(publishedAt, publishedAt.minusSeconds(60))
                .transitionTo(PublicationStatus.SCHEDULED, publishedAt.minusSeconds(30))
                .transitionTo(PublicationStatus.APPROVED, publishedAt.minusSeconds(10))
                .transitionTo(PublicationStatus.PUBLISHING, publishedAt.minusSeconds(5))
                .published(videoId, "https://youtube.com/watch?v=" + videoId, publishedAt);
        return publications.save(pub);
    }

    private void deleteAccountData(UUID id) {
        QuarkusTransaction.requiringNew().run(() -> {
            entityManager.createNativeQuery("delete from publication where account_id = :id")
                    .setParameter("id", id).executeUpdate();
            entityManager.createNativeQuery("delete from youtube_quota_usage where account_id = :id")
                    .setParameter("id", id).executeUpdate();
            entityManager.createNativeQuery("delete from credential where account_id = :id")
                    .setParameter("id", id).executeUpdate();
            entityManager.createNativeQuery("delete from social_account where id = :id")
                    .setParameter("id", id).executeUpdate();
        });
    }

    public static final class YouTubeMetricsProfile implements QuarkusTestProfile {

        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of(
                    "quarkus.arc.exclude-types",
                    "dev.omatheusmesmo.ahem.support.FakeMetricsPort,dev.omatheusmesmo.ahem.adapter.out.network.x.XOAuthProvider,dev.omatheusmesmo.ahem.adapter.out.network.x.XPublisher,dev.omatheusmesmo.ahem.adapter.out.network.x.XMetrics,dev.omatheusmesmo.ahem.adapter.out.network.linkedin.LinkedInOAuthProvider,dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramOAuthProvider,dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramAccountHealthEnricher,dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramCarouselPublisher,dev.omatheusmesmo.ahem.adapter.out.network.youtube.YouTubePublisher,dev.omatheusmesmo.ahem.adapter.out.network.youtube.YouTubeAccountHealthEnricher",
                    "ahem.networks.youtube.enabled", "true",
                    "ahem.networks.youtube.client-id", "fake-google-client",
                    "ahem.networks.youtube.client-secret", "fake-google-secret");
        }
    }
}
