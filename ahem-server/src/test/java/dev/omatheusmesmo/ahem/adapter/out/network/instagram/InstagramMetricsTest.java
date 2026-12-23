package dev.omatheusmesmo.ahem.adapter.out.network.instagram;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;

import org.hamcrest.Matchers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.github.tomakehurst.wiremock.client.WireMock;

import dev.omatheusmesmo.ahem.application.port.CredentialVault;
import dev.omatheusmesmo.ahem.application.port.MetricSnapshotRepository;
import dev.omatheusmesmo.ahem.application.port.MetricsPort.CollectResult;
import dev.omatheusmesmo.ahem.application.port.PublicationRepository;
import dev.omatheusmesmo.ahem.application.port.SocialAccountRepository;
import dev.omatheusmesmo.ahem.application.tenancy.AcrossOwners;
import dev.omatheusmesmo.ahem.application.tenancy.OwnerScope;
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
import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.MutableClock;
import dev.omatheusmesmo.ahem.support.OAuthTestResource;
import dev.omatheusmesmo.ahem.support.Owners;
import io.quarkiverse.wiremock.devservice.ConnectWireMock;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import io.restassured.http.ContentType;
import io.restassured.response.Response;

@AcrossOwners
@QuarkusTest
@QuarkusTestResource(OAuthTestResource.class)
@ConnectWireMock(restClient = "instagram-graph")
@TestProfile(InstagramMetricsTest.InstagramMetricsProfile.class)
class InstagramMetricsTest {

    private static final Instant T0 = Instant.parse("2026-12-19T18:00:00Z");
    private static final String VERSION = "/v27.0";
    private static final String ACCESS = "ig-metrics-access-token";
    private static final String DEFAULT_CAROUSEL_METRICS = "views,reach,likes,comments,shares,saved,total_interactions,profile_visits,follows";
    private static final String DEFAULT_REEL_METRICS = "views,reach,likes,comments,shares,saved,total_interactions,ig_reels_avg_watch_time";

    WireMock wiremock;

    @Inject
    InstagramMetrics instagramMetrics;

    @Inject
    PublicationRepository publications;

    @Inject
    MetricSnapshotRepository snapshots;

    @Inject
    SocialAccountRepository accounts;

    @Inject
    CredentialVault vault;

    @Inject
    OwnerScope scope;

    @Inject
    MutableClock clock;

    @Inject
    EntityManager entityManager;

    private UUID accountId;
    private UUID seriesId;

    @BeforeEach
    void setUp() {
        wiremock.resetMappings();
        wiremock.resetRequests();
        clock.fix(T0);
        accountId = seedAccount();
    }

    @AfterEach
    void tearDown() {
        clock.reset();
        if (accountId != null) {
            deleteAccountData(accountId);
            accountId = null;
        }
        if (seriesId != null) {
            deleteSeriesData(seriesId);
            seriesId = null;
        }
    }

    @Test
    void mapsCarouselAndReelWithBothResponseShapes() {
        Publication carousel = seedPublished(null, PublicationFormat.INSTAGRAM_CAROUSEL, "ig-carousel-1",
                T0.minus(Duration.ofHours(48)));
        Publication reel = seedPublished(null, PublicationFormat.INSTAGRAM_REEL, "ig-reel-1",
                T0.minus(Duration.ofHours(48)));

        wiremock.register(get(urlPathEqualTo(VERSION + "/ig-carousel-1/insights"))
                .withQueryParam("metric", equalTo(DEFAULT_CAROUSEL_METRICS))
                .withQueryParam("access_token", equalTo(ACCESS))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("""
                                {
                                  "data": [
                                    {"name": "views", "values": [{"value": 2000}]},
                                    {"name": "reach", "values": [{"value": 1600}]},
                                    {"name": "likes", "total_value": {"value": 180}},
                                    {"name": "comments", "values": [{"value": 19}]},
                                    {"name": "shares", "total_value": {"value": 12}},
                                    {"name": "saved", "total_value": {"value": 64}},
                                    {"name": "total_interactions", "total_value": {"value": 275}},
                                    {"name": "profile_visits", "values": [{"value": 42}]},
                                    {"name": "follows", "total_value": {"value": 11}}
                                  ]
                                }
                                """)));

        wiremock.register(get(urlPathEqualTo(VERSION + "/ig-reel-1/insights"))
                .withQueryParam("metric", equalTo(DEFAULT_REEL_METRICS))
                .withQueryParam("access_token", equalTo(ACCESS))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("""
                                {
                                  "data": [
                                    {"name": "views", "total_value": {"value": 5400}},
                                    {"name": "likes", "values": [{"value": 410}]},
                                    {"name": "comments", "total_value": {"value": 27}},
                                    {"name": "shares", "values": [{"value": 33}]},
                                    {"name": "saved", "total_value": {"value": 108}},
                                    {"name": "ig_reels_avg_watch_time", "values": [{"value": 16250}]}
                                  ]
                                }
                                """)));

        CollectResult.Collected carouselCollected = assertInstanceOf(CollectResult.Collected.class,
                instagramMetrics.collect(carousel));
        MetricValues carouselValues = carouselCollected.values();
        assertEquals(2000L, carouselValues.impressions());
        assertEquals(180L, carouselValues.likes());
        assertEquals(19L, carouselValues.comments());
        assertEquals(12L, carouselValues.reposts());
        assertEquals(64L, carouselValues.saves());
        assertEquals(42L, carouselValues.profileVisits());
        assertEquals(11L, carouselValues.follows());
        assertNull(carouselValues.linkClicks());
        assertNull(carouselValues.videoViews());
        assertNull(carouselValues.avgWatchSeconds());
        assertNotNull(carouselCollected.note());
        assertTrue(carouselCollected.note().contains("views"));

        CollectResult.Collected reelCollected = assertInstanceOf(CollectResult.Collected.class,
                instagramMetrics.collect(reel));
        MetricValues reelValues = reelCollected.values();
        assertEquals(5400L, reelValues.impressions());
        assertEquals(5400L, reelValues.videoViews());
        assertEquals(410L, reelValues.likes());
        assertEquals(27L, reelValues.comments());
        assertEquals(33L, reelValues.reposts());
        assertEquals(108L, reelValues.saves());
        assertEquals(new BigDecimal("16.25"), reelValues.avgWatchSeconds());
        assertNull(reelValues.profileVisits());
        assertNull(reelValues.follows());
        assertNotNull(reelCollected.note());
        assertTrue(reelCollected.note().contains("views"));
    }

    @Test
    void rejectionOfAnAlreadyReplacedTokenDoesNotMarkTheAccount() throws Exception {
        Publication carousel = seedPublished(null, PublicationFormat.INSTAGRAM_CAROUSEL, "ig-replaced",
                T0.minus(Duration.ofHours(48)));
        wiremock.register(get(urlPathEqualTo(VERSION + "/ig-replaced/insights"))
                .willReturn(aResponse().withStatus(401).withFixedDelay(2000)));

        try (ExecutorService executor = Executors.newSingleThreadExecutor()) {
            Future<CollectResult> collected = executor
                    .submit(() -> scope.actingAs(Owners.admin(), () -> instagramMetrics.collect(carousel)));
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while (wiremock.find(getRequestedFor(urlPathEqualTo(VERSION + "/ig-replaced/insights"))).isEmpty()) {
                assertTrue(System.nanoTime() < deadline);
                TimeUnit.MILLISECONDS.sleep(20);
            }
            vault.store(accountId, CredentialKind.ACCESS_TOKEN, Secret.of("ig-replacement"),
                    T0.plus(Duration.ofDays(60)));
            collected.get(30, TimeUnit.SECONDS);
        }

        assertEquals(AccountStatus.ACTIVE, accounts.findByIdAcrossOwners(accountId).orElseThrow().status());
    }

    @Test
    void rejectedUnsupportedMetricRetriesOnceWithoutItAndRecordsNote() {
        Publication carousel = seedPublished(null, PublicationFormat.INSTAGRAM_CAROUSEL, "ig-retry-metric",
                T0.minus(Duration.ofHours(48)));
        String reducedMetrics = "views,reach,likes,comments,shares,saved,total_interactions,follows";

        wiremock.register(get(urlPathEqualTo(VERSION + "/ig-retry-metric/insights"))
                .withQueryParam("metric", equalTo(DEFAULT_CAROUSEL_METRICS))
                .willReturn(aResponse().withStatus(400).withHeader("Content-Type", "application/json")
                        .withBody("{\"error\":{\"message\":\"(#100) The following metrics are not supported: profile_visits\","
                                + "\"type\":\"OAuthException\",\"code\":100}}")));

        wiremock.register(get(urlPathEqualTo(VERSION + "/ig-retry-metric/insights"))
                .withQueryParam("metric", equalTo(reducedMetrics))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("""
                                {
                                  "data": [
                                    {"name": "views", "values": [{"value": 1000}]},
                                    {"name": "likes", "total_value": {"value": 55}},
                                    {"name": "saved", "total_value": {"value": 25}},
                                    {"name": "follows", "values": [{"value": 3}]}
                                  ]
                                }
                                """)));

        CollectResult.Collected collected = assertInstanceOf(CollectResult.Collected.class,
                instagramMetrics.collect(carousel));
        assertEquals(1000L, collected.values().impressions());
        assertEquals(55L, collected.values().likes());
        assertEquals(25L, collected.values().saves());
        assertEquals(3L, collected.values().follows());
        assertNull(collected.values().profileVisits());
        assertNotNull(collected.note());
        assertTrue(collected.note().contains("profile_visits"));
        assertTrue(collected.note().contains("views"));

        wiremock.verify(1, getRequestedFor(urlPathEqualTo(VERSION + "/ig-retry-metric/insights"))
                .withQueryParam("metric", equalTo(DEFAULT_CAROUSEL_METRICS)));
        wiremock.verify(1, getRequestedFor(urlPathEqualTo(VERSION + "/ig-retry-metric/insights"))
                .withQueryParam("metric", equalTo(reducedMetrics)));
    }

    @Test
    void emptyInsightsProduceNullColumnsRatherThanZeros() {
        Publication carousel = seedPublished(null, PublicationFormat.INSTAGRAM_CAROUSEL, "ig-empty-1",
                T0.minus(Duration.ofHours(1)));

        wiremock.register(get(urlPathEqualTo(VERSION + "/ig-empty-1/insights"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("{\"data\":[]}")));

        CollectResult.Collected collected = assertInstanceOf(CollectResult.Collected.class,
                instagramMetrics.collect(carousel));
        assertEquals(MetricValues.empty(), collected.values());
        assertNull(collected.note());
    }

    @Test
    void tokenErrorMarksAccountNeedsReauthAndReturnsRetryable() {
        Publication carousel = seedPublished(null, PublicationFormat.INSTAGRAM_CAROUSEL, "ig-token-error",
                T0.minus(Duration.ofHours(48)));

        wiremock.register(get(urlPathEqualTo(VERSION + "/ig-token-error/insights"))
                .willReturn(aResponse().withStatus(400).withHeader("Content-Type", "application/json")
                        .withBody("{\"error\":{\"message\":\"Error validating access token\","
                                + "\"type\":\"OAuthException\",\"code\":190,\"error_subcode\":463}}")));

        CollectResult.Retryable retryable = assertInstanceOf(CollectResult.Retryable.class,
                instagramMetrics.collect(carousel));
        assertTrue(retryable.reason().contains("Reconnect the account"));
        SocialAccount updated = accounts.findById(Owners.admin(), accountId).orElseThrow();
        assertEquals(AccountStatus.NEEDS_REAUTH, updated.status());
    }

    @Test
    void rateLimitIsRetryableWithRetryAfterAndPermissionErrorIsUnavailable() {
        Publication rateLimited = seedPublished(null, PublicationFormat.INSTAGRAM_CAROUSEL, "ig-rate-limit",
                T0.minus(Duration.ofHours(48)));
        Publication forbidden = seedPublished(null, PublicationFormat.INSTAGRAM_REEL, "ig-forbidden",
                T0.minus(Duration.ofHours(48)));

        wiremock.register(get(urlPathEqualTo(VERSION + "/ig-rate-limit/insights"))
                .willReturn(aResponse().withStatus(400)
                        .withHeader("Content-Type", "application/json")
                        .withHeader("Retry-After", "45")
                        .withBody("{\"error\":{\"message\":\"Application request limit reached\","
                                + "\"type\":\"OAuthException\",\"code\":4}}")));

        wiremock.register(get(urlPathEqualTo(VERSION + "/ig-forbidden/insights"))
                .willReturn(aResponse().withStatus(403)
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"error\":{\"message\":\"Permission denied\","
                                + "\"type\":\"OAuthException\",\"code\":10}}")));

        CollectResult.Retryable retryable = assertInstanceOf(CollectResult.Retryable.class,
                instagramMetrics.collect(rateLimited));
        assertEquals(Duration.ofSeconds(45), retryable.retryAfter());

        assertInstanceOf(CollectResult.Unavailable.class, instagramMetrics.collect(forbidden));
    }

    @Test
    void seriesMetricsComputesSavesPer1000FromCollectedCarouselAndPurgesApiInsightsOnDisconnect() {
        String slug = "ig-metrics-" + UUID.randomUUID().toString().substring(0, 8);
        String editorKey = ApiKeys.secretWith("editor");
        String readerKey = ApiKeys.secretWith("reader");

        String seriesIdRaw = ApiKeys.withKey(editorKey)
                .contentType(ContentType.JSON)
                .body(Map.of("slug", slug, "title", "Instagram Insights Series", "timezone", "America/Sao_Paulo"))
                .when().post("/api/v1/series")
                .then().statusCode(201)
                .extract().path("id");
        seriesId = UUID.fromString(seriesIdRaw);

        UUID postId = seedPost(seriesId, 1, "post-01", "Carousel 01");
        Publication carousel = seedPublished(postId, PublicationFormat.INSTAGRAM_CAROUSEL, "ig-series-1",
                T0.minus(Duration.ofHours(48)));

        wiremock.register(get(urlPathEqualTo(VERSION + "/ig-series-1/insights"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("""
                                {
                                  "data": [
                                    {"name": "views", "values": [{"value": 1500}]},
                                    {"name": "likes", "total_value": {"value": 90}},
                                    {"name": "comments", "values": [{"value": 12}]},
                                    {"name": "shares", "total_value": {"value": 15}},
                                    {"name": "saved", "total_value": {"value": 45}},
                                    {"name": "profile_visits", "values": [{"value": 24}]},
                                    {"name": "follows", "total_value": {"value": 6}}
                                  ]
                                }
                                """)));

        ApiKeys.withKey(editorKey)
                .when().post("/api/v1/publications/" + carousel.id() + "/metrics/collect")
                .then().statusCode(201)
                .body("source", Matchers.equalTo("API"))
                .body("impressions", Matchers.equalTo(1500))
                .body("saves", Matchers.equalTo(45));

        Response seriesResponse = ApiKeys.withKey(readerKey)
                .when().get("/api/v1/series/" + slug + "/metrics")
                .then().statusCode(200)
                .body("series", Matchers.equalTo(slug))
                .body("rows", hasSize(1))
                .body("rows[0].network", Matchers.equalTo("instagram"))
                .body("rows[0].format", Matchers.equalTo("carousel"))
                .body("rows[0].impressions", Matchers.equalTo(1500))
                .body("rows[0].saves", Matchers.equalTo(45))
                .body("rows[0].notes", containsString("views"))
                .extract().response();
        assertEquals(30.0, seriesResponse.jsonPath().getDouble("rows[0].savesPer1000"), 0.0001);

        snapshots.save(Owners.admin(), new MetricSnapshot(
                UUID.randomUUID(),
                carousel.id(),
                T0.plus(Duration.ofMinutes(5)),
                48,
                new MetricValues(null, null, null, null, 50L, null, null, null, null, null),
                MetricSource.MANUAL,
                "manual check"));

        int purged = snapshots.deleteNonManualByAccountAcrossOwners(accountId);
        assertEquals(1, purged);

        List<MetricSnapshot> remaining = snapshots.findByPublication(Owners.admin(), carousel.id());
        assertEquals(1, remaining.size());
        assertEquals(MetricSource.MANUAL, remaining.getFirst().source());
        assertEquals(50L, remaining.getFirst().values().saves());
    }

    private UUID seedAccount() {
        UUID id = UUID.randomUUID();
        accounts.save(new SocialAccount(id, Owners.admin(), Network.INSTAGRAM, "ig-user-" + id, "@igmetrics", "IG Metrics",
                AccountStatus.ACTIVE, T0, T0));
        vault.store(id, CredentialKind.ACCESS_TOKEN, Secret.of(ACCESS), T0.plus(Duration.ofDays(30)));
        return id;
    }

    private UUID seedPost(UUID targetSeriesId, int ordinal, String slug, String title) {
        UUID postId = UUID.randomUUID();
        QuarkusTransaction.requiringNew().run(() -> entityManager.createNativeQuery("""
                insert into post (id, series_id, ordinal, slug, title)
                values (:id, :seriesId, :ordinal, :slug, :title)
                """)
                .setParameter("id", postId)
                .setParameter("seriesId", targetSeriesId)
                .setParameter("ordinal", ordinal)
                .setParameter("slug", slug)
                .setParameter("title", title)
                .executeUpdate());
        return postId;
    }

    private Publication seedPublished(UUID postId, PublicationFormat format, String mediaId, Instant publishedAt) {
        UUID pubId = UUID.randomUUID();
        Publication draft = Publication.draft(pubId, Owners.admin(), postId, accountId, format, false,
                List.of(new PublicationItem(UUID.randomUUID(), 0, "Title", "Caption")),
                publishedAt.minusSeconds(120));
        Publication published = draft.scheduledFor(publishedAt, publishedAt.minusSeconds(60))
                .transitionTo(PublicationStatus.SCHEDULED, publishedAt.minusSeconds(30))
                .transitionTo(PublicationStatus.APPROVED, publishedAt.minusSeconds(10))
                .transitionTo(PublicationStatus.PUBLISHING, publishedAt.minusSeconds(5))
                .published(mediaId, "https://www.instagram.com/p/" + mediaId + "/", publishedAt);
        return publications.save(published);
    }

    private void deleteAccountData(UUID targetAccountId) {
        QuarkusTransaction.requiringNew().run(() -> {
            entityManager.createNativeQuery("delete from publication where account_id = :accountId")
                    .setParameter("accountId", targetAccountId).executeUpdate();
            entityManager.createNativeQuery("delete from credential where account_id = :accountId")
                    .setParameter("accountId", targetAccountId).executeUpdate();
            entityManager.createNativeQuery("delete from social_account where id = :accountId")
                    .setParameter("accountId", targetAccountId).executeUpdate();
        });
    }

    private void deleteSeriesData(UUID targetSeriesId) {
        QuarkusTransaction.requiringNew().run(() -> {
            entityManager.createNativeQuery("delete from post where series_id = :seriesId")
                    .setParameter("seriesId", targetSeriesId).executeUpdate();
            entityManager.createNativeQuery("delete from series where id = :seriesId")
                    .setParameter("seriesId", targetSeriesId).executeUpdate();
        });
    }

    public static final class InstagramMetricsProfile implements QuarkusTestProfile {

        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of(
                    "quarkus.arc.exclude-types",
                    "dev.omatheusmesmo.ahem.support.FakeMetricsPort,dev.omatheusmesmo.ahem.adapter.out.network.x.XOAuthProvider,dev.omatheusmesmo.ahem.adapter.out.network.x.XPublisher,dev.omatheusmesmo.ahem.adapter.out.network.x.XMetrics,dev.omatheusmesmo.ahem.adapter.out.network.linkedin.LinkedInOAuthProvider,dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramOAuthProvider,dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramAccountHealthEnricher,dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramCarouselPublisher,dev.omatheusmesmo.ahem.adapter.out.network.youtube.YouTubeOAuthProvider,dev.omatheusmesmo.ahem.adapter.out.network.youtube.YouTubePublisher,dev.omatheusmesmo.ahem.adapter.out.network.youtube.YouTubeAccountHealthEnricher,dev.omatheusmesmo.ahem.adapter.out.network.youtube.YouTubeMetrics,dev.omatheusmesmo.ahem.adapter.out.network.youtube.YouTubeMetricsReconfirmationJob");
        }
    }
}
