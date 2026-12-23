package dev.omatheusmesmo.ahem.adapter.out.network.x;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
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

import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.github.tomakehurst.wiremock.client.WireMock;

import dev.omatheusmesmo.ahem.application.port.CredentialVault;
import dev.omatheusmesmo.ahem.application.port.MetricsPort.CollectResult;
import dev.omatheusmesmo.ahem.application.port.PublicationRepository;
import dev.omatheusmesmo.ahem.application.port.PublicationStepRepository;
import dev.omatheusmesmo.ahem.application.port.SocialAccountRepository;
import dev.omatheusmesmo.ahem.application.port.XReadCostRepository;
import dev.omatheusmesmo.ahem.application.tenancy.AcrossOwners;
import dev.omatheusmesmo.ahem.domain.AccountStatus;
import dev.omatheusmesmo.ahem.domain.CredentialKind;
import dev.omatheusmesmo.ahem.domain.MetricValues;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Publication;
import dev.omatheusmesmo.ahem.domain.PublicationFormat;
import dev.omatheusmesmo.ahem.domain.PublicationItem;
import dev.omatheusmesmo.ahem.domain.PublicationStatus;
import dev.omatheusmesmo.ahem.domain.PublicationStep;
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
@ConnectWireMock(restClient = "x-api")
@TestProfile(XMetricsTest.XMetricsProfile.class)
class XMetricsTest {

    private static final Instant T0 = Instant.parse("2026-12-17T12:00:00Z");
    private static final String ACCESS = "x-metrics-access-token";

    WireMock wiremock;

    @Inject
    XMetrics xMetrics;

    @Inject
    PublicationRepository publications;

    @Inject
    PublicationStepRepository steps;

    @Inject
    SocialAccountRepository accounts;

    @Inject
    CredentialVault vault;

    @Inject
    XReadCostRepository readCosts;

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
        accountId = seedAccount();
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
    void mapsFirstPostMetricsSumsThreadLinkClicksAndRecordsReadCost() {
        Instant publishedAt = T0.minus(Duration.ofDays(2));
        Publication pub = seedThread(publishedAt, List.of("1001", "1002", "1003"));

        wiremock.register(get(urlPathEqualTo("/2/tweets"))
                .withQueryParam("ids", equalTo("1001,1002,1003"))
                .withQueryParam("tweet.fields", equalTo("public_metrics,non_public_metrics,organic_metrics"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("""
                                {
                                  "data": [
                                    {
                                      "id": "1001",
                                      "public_metrics": {
                                        "impression_count": 1200,
                                        "like_count": 45,
                                        "reply_count": 8,
                                        "retweet_count": 10,
                                        "quote_count": 3,
                                        "bookmark_count": 19
                                      },
                                      "non_public_metrics": {
                                        "impression_count": 1250,
                                        "url_link_clicks": 2,
                                        "user_profile_clicks": 11
                                      },
                                      "attachments": {
                                        "media_keys": ["7_vid_1"]
                                      }
                                    },
                                    {
                                      "id": "1002",
                                      "public_metrics": {
                                        "impression_count": 400,
                                        "like_count": 9,
                                        "reply_count": 1,
                                        "retweet_count": 0,
                                        "quote_count": 0,
                                        "bookmark_count": 2
                                      },
                                      "non_public_metrics": {
                                        "url_link_clicks": 5
                                      }
                                    },
                                    {
                                      "id": "1003",
                                      "public_metrics": {
                                        "impression_count": 250,
                                        "like_count": 4,
                                        "reply_count": 0,
                                        "retweet_count": 0,
                                        "quote_count": 0,
                                        "bookmark_count": 1
                                      },
                                      "organic_metrics": {
                                        "url_link_clicks": 7
                                      }
                                    }
                                  ],
                                  "includes": {
                                    "media": [
                                      {
                                        "media_key": "7_vid_1",
                                        "type": "video",
                                        "public_metrics": {
                                          "view_count": 640
                                        }
                                      }
                                    ]
                                  }
                                }
                                """)));

        CollectResult result = xMetrics.collect(pub);
        CollectResult.Collected collected = assertInstanceOf(CollectResult.Collected.class, result);
        MetricValues values = collected.values();

        assertNull(collected.note());
        assertEquals(1250L, values.impressions());
        assertEquals(45L, values.likes());
        assertEquals(8L, values.comments());
        assertEquals(13L, values.reposts());
        assertEquals(19L, values.saves());
        assertEquals(11L, values.profileVisits());
        assertEquals(14L, values.linkClicks());
        assertEquals(640L, values.videoViews());

        BigDecimal spent = readCosts.sumCostUsd(Owners.admin(), T0.minus(Duration.ofDays(1)), T0.plus(Duration.ofDays(1)));
        assertEquals(new BigDecimal("0.015000"), spent);
    }

    @Test
    void outsideNonPublicWindowRequestsOnlyPublicMetrics() {
        Instant publishedAt = T0.minus(Duration.ofDays(31));
        Publication pub = seedThread(publishedAt, List.of("2001"));

        wiremock.register(get(urlPathEqualTo("/2/tweets"))
                .withQueryParam("ids", equalTo("2001"))
                .withQueryParam("tweet.fields", equalTo("public_metrics"))
                .withQueryParam("media.fields", equalTo("public_metrics"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("""
                                {
                                  "data": [
                                    {
                                      "id": "2001",
                                      "public_metrics": {
                                        "impression_count": 800,
                                        "like_count": 20,
                                        "reply_count": 4,
                                        "retweet_count": 5,
                                        "quote_count": 2,
                                        "bookmark_count": 9
                                      },
                                      "non_public_metrics": {
                                        "impression_count": 999,
                                        "url_link_clicks": 88,
                                        "user_profile_clicks": 77
                                      }
                                    }
                                  ]
                                }
                                """)));

        CollectResult result = xMetrics.collect(pub);
        CollectResult.Collected collected = assertInstanceOf(CollectResult.Collected.class, result);
        MetricValues values = collected.values();

        assertEquals(800L, values.impressions());
        assertEquals(20L, values.likes());
        assertEquals(4L, values.comments());
        assertEquals(7L, values.reposts());
        assertEquals(9L, values.saves());
        assertNull(values.profileVisits());
        assertNull(values.linkClicks());
        assertNotNull(collected.note());
        assertTrue(collected.note().contains("public_metrics"));

        wiremock.verify(1, getRequestedFor(urlPathEqualTo("/2/tweets"))
                .withQueryParam("tweet.fields", equalTo("public_metrics")));
    }

    @Test
    void budgetExhaustedReturnsUnavailableWithoutCallingX() {
        Instant publishedAt = T0.minus(Duration.ofDays(1));
        Publication pub = seedThread(publishedAt, List.of("3001", "3002"));
        readCosts.record(accountId, pub.id(), 1, new BigDecimal("0.015000"), T0);

        CollectResult result = xMetrics.collect(pub);
        CollectResult.Unavailable unavailable = assertInstanceOf(CollectResult.Unavailable.class, result);
        assertEquals("X budget exhausted", unavailable.reason());
        wiremock.verify(0, getRequestedFor(urlPathEqualTo("/2/tweets")));
    }

    @Test
    void rateLimitReturnsRetryableHonouringRetryAfter() {
        Instant publishedAt = T0.minus(Duration.ofDays(1));
        Publication pub = seedThread(publishedAt, List.of("4001"));

        wiremock.register(get(urlPathEqualTo("/2/tweets"))
                .willReturn(aResponse().withStatus(429)
                        .withHeader("Retry-After", "120")
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"title\":\"Too Many Requests\",\"detail\":\"Rate limit exceeded\"}")));

        CollectResult result = xMetrics.collect(pub);
        CollectResult.Retryable retryable = assertInstanceOf(CollectResult.Retryable.class, result);
        assertEquals(Duration.ofSeconds(120), retryable.retryAfter());
    }

    private UUID seedAccount() {
        UUID id = UUID.randomUUID();
        accounts.save(new SocialAccount(id, Owners.admin(), Network.X, "x-metrics-" + id, "@xmetrics", "X Metrics",
                AccountStatus.ACTIVE, T0, T0));
        vault.store(id, CredentialKind.ACCESS_TOKEN, Secret.of(ACCESS), T0.plus(Duration.ofHours(2)));
        return id;
    }

    private Publication seedThread(Instant publishedAt, List<String> tweetIds) {
        UUID pubId = UUID.randomUUID();
        List<PublicationItem> items = List.of(
                new PublicationItem(UUID.randomUUID(), 0, null, "Thread lead"));
        Publication pub = Publication.draft(pubId, Owners.admin(), null, accountId, PublicationFormat.X_THREAD, false, items,
                publishedAt.minusSeconds(60))
                .scheduledFor(publishedAt, publishedAt.minusSeconds(60))
                .transitionTo(PublicationStatus.SCHEDULED, publishedAt.minusSeconds(30))
                .transitionTo(PublicationStatus.APPROVED, publishedAt.minusSeconds(10))
                .transitionTo(PublicationStatus.PUBLISHING, publishedAt.minusSeconds(5))
                .published(tweetIds.getFirst(), "https://x.com/xmetrics/status/" + tweetIds.getFirst(), publishedAt);
        Publication saved = publications.save(pub);
        for (int index = 0; index < tweetIds.size(); index++) {
            steps.save(PublicationStep.pending(UUID.randomUUID(), pubId, index, XStepAction.createPost(index),
                    publishedAt).markDone(tweetIds.get(index), null, publishedAt));
        }
        return saved;
    }

    private void deleteAccountData(UUID id) {
        QuarkusTransaction.requiringNew().run(() -> {
            entityManager.createNativeQuery("delete from x_read_cost where account_id = :id")
                    .setParameter("id", id).executeUpdate();
            entityManager.createNativeQuery("delete from publication where account_id = :id")
                    .setParameter("id", id).executeUpdate();
            entityManager.createNativeQuery("delete from credential where account_id = :id")
                    .setParameter("id", id).executeUpdate();
            entityManager.createNativeQuery("delete from social_account where id = :id")
                    .setParameter("id", id).executeUpdate();
        });
    }

    public static final class XMetricsProfile implements QuarkusTestProfile {

        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of(
                    "quarkus.arc.exclude-types",
                    "dev.omatheusmesmo.ahem.support.FakeMetricsPort,dev.omatheusmesmo.ahem.support.FakePublisher,dev.omatheusmesmo.ahem.support.FakeOAuthProvider,dev.omatheusmesmo.ahem.adapter.out.network.x.XPublisher,dev.omatheusmesmo.ahem.adapter.out.network.linkedin.LinkedInOAuthProvider,dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramOAuthProvider,dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramAccountHealthEnricher,dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramCarouselPublisher,dev.omatheusmesmo.ahem.adapter.out.network.youtube.YouTubeOAuthProvider,dev.omatheusmesmo.ahem.adapter.out.network.youtube.YouTubePublisher,dev.omatheusmesmo.ahem.adapter.out.network.youtube.YouTubeAccountHealthEnricher,dev.omatheusmesmo.ahem.adapter.out.network.youtube.YouTubeMetrics,dev.omatheusmesmo.ahem.adapter.out.network.youtube.YouTubeMetricsReconfirmationJob",
                    "ahem.networks.x.price.read", "0.005",
                    "ahem.networks.x.monthly-budget", "0.02");
        }
    }
}
