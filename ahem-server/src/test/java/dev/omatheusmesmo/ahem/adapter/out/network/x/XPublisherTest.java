package dev.omatheusmesmo.ahem.adapter.out.network.x;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.containing;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlMatching;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.github.tomakehurst.wiremock.client.BasicCredentials;
import com.github.tomakehurst.wiremock.client.WireMock;

import dev.omatheusmesmo.ahem.application.media.MediaService;
import dev.omatheusmesmo.ahem.application.network.x.XCostEstimator;
import dev.omatheusmesmo.ahem.application.oauth.OAuthProviderIndex;
import dev.omatheusmesmo.ahem.application.port.CredentialVault;
import dev.omatheusmesmo.ahem.application.port.PublicationRepository;
import dev.omatheusmesmo.ahem.application.port.PublicationStepRepository;
import dev.omatheusmesmo.ahem.application.port.SocialAccountRepository;
import dev.omatheusmesmo.ahem.application.publishing.PublicationDispatcher;
import dev.omatheusmesmo.ahem.application.tenancy.AcrossOwners;
import dev.omatheusmesmo.ahem.domain.AccountStatus;
import dev.omatheusmesmo.ahem.domain.CredentialKind;
import dev.omatheusmesmo.ahem.domain.MediaRole;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Publication;
import dev.omatheusmesmo.ahem.domain.PublicationFormat;
import dev.omatheusmesmo.ahem.domain.PublicationItem;
import dev.omatheusmesmo.ahem.domain.PublicationItemMedia;
import dev.omatheusmesmo.ahem.domain.PublicationStatus;
import dev.omatheusmesmo.ahem.domain.PublicationStep;
import dev.omatheusmesmo.ahem.domain.PublicationStepStatus;
import dev.omatheusmesmo.ahem.domain.Secret;
import dev.omatheusmesmo.ahem.domain.SocialAccount;
import dev.omatheusmesmo.ahem.support.CapturedLog;
import dev.omatheusmesmo.ahem.support.MediaFixtures;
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
@ConnectWireMock(restClient = "x-media")
@TestProfile(XPublisherTest.XPublisherProfile.class)
class XPublisherTest {

    private static final Instant T0 = Instant.parse("2026-12-17T10:00:00Z");
    private static final String ACCESS = "test-access-token";

    WireMock wiremock;

    @Inject
    PublicationDispatcher dispatcher;

    @Inject
    PublicationRepository publications;

    @Inject
    PublicationStepRepository steps;

    @Inject
    SocialAccountRepository accounts;

    @Inject
    CredentialVault vault;

    @Inject
    MediaService mediaService;

    @Inject
    XCostEstimator xCostEstimator;

    @Inject
    MutableClock clock;

    @Inject
    EntityManager entityManager;

    @Inject
    OAuthProviderIndex providers;

    private UUID accountId;
    private final AtomicInteger tweetCounter = new AtomicInteger(1000);
    private final AtomicInteger mediaCounter = new AtomicInteger(5000);

    @BeforeEach
    void setUp() {
        wiremock.resetMappings();
        wiremock.resetRequests();
        clock.fix(T0);
        accountId = seedAccount();
        stubTokenRefresh();
        stubMediaPipeline();
        stubTweetCreate();
        stubTimelineLookup(null);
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
    void everyCallToTheNetworkIsLoggedWithThePublicationAndWithoutTheToken() {
        UUID pubId = insertSingleItem(uploadImage(), "Logged", false);
        wiremock.register(post(urlPathEqualTo("/2/tweets")).atPriority(1)
                .willReturn(aResponse().withStatus(429)
                        .withHeader("Content-Type", "application/json")
                        .withHeader("x-rate-limit-remaining", "0")
                        .withHeader("x-rate-limit-reset", "1766000000")
                        .withBody("{\"title\":\"Too Many Requests\",\"account\":\"person@example.test\"}")));

        CapturedLog log = CapturedLog.open();
        try {
            dispatcher.dispatchDue("x-test");
        } finally {
            log.close();
        }

        List<CapturedLog.Line> calls = log.events("outbound.completed", "publicationId", pubId);
        assertEquals(log.events("outbound.completed").size(), calls.size(), "Every call belongs to the publication");
        CapturedLog.Line refused = calls.stream().filter(line -> "429".equals(line.get("status"))).findFirst()
                .orElseThrow();
        assertEquals("WARN", refused.level());
        assertEquals("POST", refused.get("method"));
        assertEquals("/2/tweets", refused.get("path"));
        assertEquals("x-rate-limit-remaining=0 x-rate-limit-reset=1766000000", refused.get("rateLimit"));
        CapturedLog.Line step = log.events("publication.step", "outcome", "RETRYABLE").getFirst();
        assertEquals(step.get("step"), refused.get("step"));
        assertEquals(step.get("runId"), refused.get("runId"));
        assertFalse(calls.stream().filter(line -> line.get("path").startsWith("/2/media")).toList().isEmpty());
        assertFalse(log.text().contains(ACCESS));
        assertFalse(log.text().contains("person@example.test"));
    }

    @Test
    void threeItemThreadUsesReplyChain() {
        UUID videoId = uploadVideo();
        UUID imageId = uploadImage();
        UUID pubId = insertThread(videoId, imageId, false);
        stubTweetCreate();

        assertEquals(1, dispatcher.dispatchDue("x-test"));

        List<PublicationStep> done = steps.findByPublication(Owners.admin(), pubId).stream()
                .filter(step -> step.status() == PublicationStepStatus.DONE)
                .toList();
        assertEquals(5, done.size());
        wiremock.verify(3, postRequestedFor(urlPathEqualTo("/2/tweets")));
        wiremock.verify(postRequestedFor(urlPathEqualTo("/2/tweets")).withRequestBody(containing("Slide"))
                .withRequestBody(containing("\"in_reply_to_tweet_id\":\"1001\"")));
        wiremock.verify(postRequestedFor(urlPathEqualTo("/2/tweets"))
                .withRequestBody(containing("https://ahem.test"))
                .withRequestBody(containing("\"in_reply_to_tweet_id\":\"1002\"")));

        Publication published = publications.findByIdAcrossOwners(pubId).orElseThrow();
        assertEquals(PublicationStatus.PUBLISHED, published.status());
        assertEquals("1001", published.externalId());
        assertTrue(published.permalink().contains("/status/1001"));
    }

    @Test
    void videoProcessingWaitsTwiceBeforeUploadStepCompletes() {
        UUID videoId = uploadVideo();
        UUID pubId = insertSingleItem(videoId, "Clip", false);

        wiremock.register(get(urlPathEqualTo("/2/media/upload"))
                .withQueryParam("command", equalTo("STATUS"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody(
                                """
                                        {"data":{"id":"9001","media_key":"mk","processing_info":{"state":"in_progress","check_after_secs":1}}}
                                        """)));

        wiremock.register(post(urlMatching("/2/media/upload/.*/finalize")).atPriority(1)
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"data":{"id":"9001","media_key":"mk","expires_after_secs":86400,
                                 "processing_info":{"state":"pending","check_after_secs":1}}}
                                """)));

        assertEquals(1, dispatcher.dispatchDue("x-test"));
        PublicationStep waiting = steps.findByPublication(Owners.admin(), pubId).getFirst();
        assertEquals(PublicationStepStatus.WAITING, waiting.status());

        clock.advance(Duration.ofSeconds(2));
        assertEquals(1, dispatcher.dispatchDue("x-test"));
        waiting = steps.findByPublication(Owners.admin(), pubId).getFirst();
        assertEquals(PublicationStepStatus.WAITING, waiting.status());
        wiremock.verify(0, postRequestedFor(urlPathEqualTo("/2/tweets")));

        wiremock.register(get(urlPathEqualTo("/2/media/upload"))
                .withQueryParam("command", equalTo("STATUS"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"data":{"id":"9001","media_key":"mk","processing_info":{"state":"succeeded"}}}
                                """)));

        clock.advance(Duration.ofSeconds(2));
        assertEquals(1, dispatcher.dispatchDue("x-test"));
        waiting = steps.findByPublication(Owners.admin(), pubId).getFirst();
        assertEquals(PublicationStepStatus.DONE, waiting.status());
    }

    @Test
    void failedVideoProcessingFailsThePublicationAndPostsNothing() {
        UUID videoId = uploadVideo();
        UUID pubId = insertSingleItem(videoId, "Clip", false);

        wiremock.register(post(urlMatching("/2/media/upload/.*/finalize")).atPriority(1)
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"data":{"id":"9001","media_key":"mk","expires_after_secs":86400,
                                 "processing_info":{"state":"pending","check_after_secs":1}}}
                                """)));
        wiremock.register(get(urlPathEqualTo("/2/media/upload"))
                .withQueryParam("command", equalTo("STATUS"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"data":{"id":"9001","media_key":"mk","processing_info":{"state":"failed",
                                 "error":{"code":1,"name":"InvalidMedia","message":"Unsupported video format"}}}}
                                """)));

        assertEquals(1, dispatcher.dispatchDue("x-test"));
        clock.advance(Duration.ofSeconds(2));
        assertEquals(1, dispatcher.dispatchDue("x-test"));

        assertEquals(PublicationStepStatus.FAILED,
                steps.findByPublication(Owners.admin(), pubId).getFirst().status());
        assertEquals(PublicationStatus.FAILED, publications.findByIdAcrossOwners(pubId).orElseThrow().status());
        wiremock.verify(0, postRequestedFor(urlPathEqualTo("/2/tweets")));
    }

    @Test
    void resumesSecondItemWithoutDuplicatingFirstTweet() {
        UUID videoId = uploadVideo();
        UUID imageId = uploadImage();
        UUID pubId = insertThread(videoId, imageId, false);
        stubTweetCreate();

        QuarkusTransaction.requiringNew().run(() -> {
            Publication pub = publications.findByIdAcrossOwners(pubId).orElseThrow();
            pub = publications.save(pub.transitionTo(PublicationStatus.PUBLISHING, T0));
            List<String> plan = List.of(
                    XStepAction.uploadMedia(0, 0),
                    XStepAction.createPost(0),
                    XStepAction.uploadMedia(1, 0),
                    XStepAction.createPost(1),
                    XStepAction.createPost(2));
            for (int i = 0; i < plan.size(); i++) {
                PublicationStep step = PublicationStep.pending(UUID.randomUUID(), pub.id(), i, plan.get(i), T0);
                if (i == 0) {
                    step = step.markDone("9001", null, T0);
                } else if (i == 1) {
                    step = step.markDone("1001", null, T0);
                } else if (i < 3) {
                    step = step.markInProgress(T0);
                }
                steps.save(step);
            }
            publications.save(pub.recordPublishedRef("1001", "https://x.com/publisher/status/1001", T0));
        });

        assertEquals(1, dispatcher.dispatchDue("x-test"));
        wiremock.verify(2, postRequestedFor(urlPathEqualTo("/2/tweets")));
    }

    @Test
    void inProgressCreateResolvesExistingTweetFromLookup() {
        UUID pubId = insertThread(null, null, false);
        stubTimelineLookup("""
                {"data":[
                  {"id":"2001","text":"Lead"},
                  {"id":"2002","text":"Slide","referenced_tweets":[{"type":"replied_to","id":"2001"}]},
                  {"id":"2003","text":"Link https://ahem.test","referenced_tweets":[{"type":"replied_to","id":"2002"}]}
                ]}
                """);

        QuarkusTransaction.requiringNew().run(() -> {
            Publication pub = publications.findByIdAcrossOwners(pubId).orElseThrow();
            pub = publications.save(pub.transitionTo(PublicationStatus.PUBLISHING, T0));
            steps.save(PublicationStep.pending(UUID.randomUUID(), pubId, 0, XStepAction.createPost(0), T0)
                    .markDone("2001", null, T0));
            steps.save(PublicationStep.pending(UUID.randomUUID(), pubId, 1, XStepAction.createPost(1), T0)
                    .markInProgress(T0));
        });

        assertEquals(1, dispatcher.dispatchDue("x-test"));
        wiremock.verify(0, postRequestedFor(urlPathEqualTo("/2/tweets")));
        PublicationStep second = steps.findByPublication(Owners.admin(), pubId).get(1);
        assertEquals(PublicationStepStatus.DONE, second.status());
        assertEquals("2002", second.externalRef());
    }

    @Test
    void mapsRateLimitToRetryableWithResetHeader() {
        UUID pubId = insertSingleItem(null, "Hello", false);
        wiremock.register(post(urlPathEqualTo("/2/tweets")).atPriority(1)
                .willReturn(aResponse().withStatus(429).withHeader("retry-after", "12")
                        .withHeader("Content-Type", "application/problem+json")
                        .withBody("{\"title\":\"Too Many Requests\"}")));

        assertEquals(1, dispatcher.dispatchDue("x-test"));
        PublicationStep step = steps.findByPublication(Owners.admin(), pubId).getLast();
        assertEquals(PublicationStepStatus.WAITING, step.status());
        assertTrue(step.lastError() != null && !step.lastError().isBlank());
    }

    @Test
    void mapsCreditsDepletedToNeedsAttention() {
        UUID pubId = insertSingleItem(null, "Hello", false);
        wiremock.register(post(urlPathEqualTo("/2/tweets")).atPriority(1)
                .willReturn(aResponse().withStatus(402).withHeader("Content-Type", "application/problem+json")
                        .withBody("{\"type\":\"https://api.x.com/2/problems/credits-depleted\",\"detail\":\"no credits\"}")));

        assertEquals(1, dispatcher.dispatchDue("x-test"));
        Publication publication = publications.findByIdAcrossOwners(pubId).orElseThrow();
        assertEquals(PublicationStatus.NEEDS_ATTENTION, publication.status());
    }

    @Test
    void mapsDuplicateContentToFatal() {
        UUID pubId = insertSingleItem(null, "Hello", false);
        wiremock.register(post(urlPathEqualTo("/2/tweets")).atPriority(1)
                .willReturn(aResponse().withStatus(403).withHeader("Content-Type", "application/problem+json")
                        .withBody("{\"detail\":\"duplicate content\"}")));

        assertEquals(1, dispatcher.dispatchDue("x-test"));
        assertEquals(PublicationStatus.FAILED, publications.findByIdAcrossOwners(pubId).orElseThrow().status());
    }

    @Test
    void refreshesAccessTokenOnceOn401ThenSucceeds() {
        UUID pubId = insertSingleItem(null, "Hello", false);
        wiremock.register(post(urlPathEqualTo("/2/tweets")).inScenario("auth").whenScenarioStateIs("Started")
                .willSetStateTo("Refreshed").willReturn(aResponse().withStatus(401).withHeader("WWW-Authenticate",
                        "Bearer")));
        wiremock.register(post(urlPathEqualTo("/2/tweets")).inScenario("auth").whenScenarioStateIs("Refreshed")
                .willReturn(aResponse().withStatus(201).withHeader("Content-Type", "application/json")
                        .withBody("{\"data\":{\"id\":\"3001\",\"text\":\"Hello\"}}")));

        assertEquals(1, dispatcher.dispatchDue("x-test"));
        assertEquals(PublicationStatus.PUBLISHED, publications.findByIdAcrossOwners(pubId).orElseThrow().status());
        wiremock.verify(postRequestedFor(urlEqualTo("/2/oauth2/token"))
                .withBasicAuth(new BasicCredentials(OAuthTestResource.X_CLIENT_ID, OAuthTestResource.X_CLIENT_SECRET)));
    }

    @Test
    void marksAccountNeedsReauthWhenRefreshFails() {
        UUID pubId = insertSingleItem(null, "Hello", false);
        wiremock.register(post(urlPathEqualTo("/2/tweets")).willReturn(aResponse().withStatus(401)));
        wiremock.register(post(urlEqualTo("/2/oauth2/token"))
                .withBasicAuth(OAuthTestResource.X_CLIENT_ID, OAuthTestResource.X_CLIENT_SECRET)
                .willReturn(aResponse().withStatus(400).withBody("{\"error\":\"invalid_grant\"}")));

        assertEquals(1, dispatcher.dispatchDue("x-test"));
        assertEquals(AccountStatus.NEEDS_REAUTH, accounts.findById(Owners.admin(), accountId).orElseThrow().status());
        Publication failed = publications.findByIdAcrossOwners(pubId).orElseThrow();
        assertTrue(failed.status() == PublicationStatus.NEEDS_ATTENTION
                || failed.status() == PublicationStatus.FAILED);
    }

    @Test
    void budgetGuardBlocksPublishWhenMonthlyCapExceeded() {
        UUID videoId = uploadVideo();
        UUID imageId = uploadImage();
        BigDecimal estimated = xCostEstimator.estimateThread(List.of(
                new PublicationItem(UUID.randomUUID(), 0, null, "Lead"),
                new PublicationItem(UUID.randomUUID(), 1, null, "Slide"),
                new PublicationItem(UUID.randomUUID(), 2, null, "https://example.com")));

        UUID existingId = UUID.randomUUID();
        Publication prior = Publication.draft(existingId, Owners.admin(), null, accountId, PublicationFormat.X_THREAD, false,
                List.of(new PublicationItem(UUID.randomUUID(), 0, null, "prior")), T0)
                .withEstimatedCost(new BigDecimal("49.99"), T0)
                .scheduledFor(T0, T0);
        publications.save(prior.transitionTo(PublicationStatus.SCHEDULED, T0));

        UUID pubId = insertThread(videoId, imageId, false);
        publications.save(publications.findByIdAcrossOwners(pubId).orElseThrow().withEstimatedCost(estimated, T0));

        assertEquals(1, dispatcher.dispatchDue("x-test"));
        assertEquals(PublicationStatus.NEEDS_ATTENTION, publications.findByIdAcrossOwners(pubId).orElseThrow().status());
    }

    @Test
    void sendsMadeWithAiWhenPublicationFlagged() {
        UUID pubId = insertSingleItem(null, "Hello", true);
        assertEquals(1, dispatcher.dispatchDue("x-test"));
        wiremock.verify(postRequestedFor(urlPathEqualTo("/2/tweets"))
                .withRequestBody(containing("\"made_with_ai\":true")));
    }

    @Test
    void aLongPostIsSentAsOnePost() {
        String text = "a".repeat(1000);
        UUID pubId = insertSingleItem(null, text, false);

        assertEquals(1, dispatcher.dispatchDue("x-test"));

        assertEquals(PublicationStatus.PUBLISHED, publications.findByIdAcrossOwners(pubId).orElseThrow().status());
        wiremock.verify(1, postRequestedFor(urlPathEqualTo("/2/tweets")).withRequestBody(containing(text)));
    }

    @Test
    void aRefusedLongPostFailsWithTheLikelyCauseAndIsNotSentAgain() {
        UUID pubId = insertSingleItem(null, "a".repeat(281), false);
        wiremock.register(post(urlPathEqualTo("/2/tweets")).atPriority(1)
                .willReturn(aResponse().withStatus(403).withHeader("Content-Type", "application/problem+json")
                        .withBody("""
                                {"title":"Forbidden","detail":"You are not permitted to perform this action.",
                                 "type":"about:blank","status":403}
                                """)));

        assertEquals(1, dispatcher.dispatchDue("x-test"));
        clock.advance(Duration.ofHours(1));
        dispatcher.dispatchDue("x-test");

        assertEquals(PublicationStatus.FAILED, publications.findByIdAcrossOwners(pubId).orElseThrow().status());
        String reason = steps.findByPublication(Owners.admin(), pubId).getFirst().lastError();
        assertTrue(reason.contains("281 characters") && reason.contains("X Premium")
                && reason.contains("not permitted"), reason);
        wiremock.verify(1, postRequestedFor(urlPathEqualTo("/2/tweets")));
    }

    @Test
    void anInterruptedLongPostIsFoundByItsFullText() {
        String text = "a".repeat(400);
        UUID pubId = insertSingleItem(null, text, false);
        stubTimelineLookup("{\"data\":[{\"id\":\"2001\",\"text\":\"aaa https://t.co/x\","
                + "\"note_tweet\":{\"text\":\"" + text + "\"}}]}");
        QuarkusTransaction.requiringNew().run(() -> {
            Publication pub = publications.findByIdAcrossOwners(pubId).orElseThrow();
            publications.save(pub.transitionTo(PublicationStatus.PUBLISHING, T0));
            steps.save(PublicationStep.pending(UUID.randomUUID(), pubId, 0, XStepAction.createPost(0), T0)
                    .markInProgress(T0));
        });

        assertEquals(1, dispatcher.dispatchDue("x-test"));

        wiremock.verify(0, postRequestedFor(urlPathEqualTo("/2/tweets")));
        assertEquals("2001", steps.findByPublication(Owners.admin(), pubId).getFirst().externalRef());
    }

    @ParameterizedTest
    @CsvSource({ "Basic, true", "Premium, true", "PremiumPlus, true", "None, false", ", false" })
    void connectingReadsWhetherTheAccountHasLongPosts(String subscription, boolean longPosts) {
        String field = subscription == null ? "" : ",\"subscription_type\":\"" + subscription + "\"";
        wiremock.register(get(urlPathEqualTo("/2/users/me"))
                .withQueryParam("user.fields", containing("subscription_type"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("{\"data\":{\"id\":\"7\",\"username\":\"p\",\"name\":\"P\"" + field + "}}")));

        assertEquals(longPosts, providers.require(Network.X).fetchIdentity(Secret.of(ACCESS)).longPosts());
    }

    private UUID insertThread(UUID videoId, UUID imageId, boolean aiGenerated) {
        List<PublicationItem> items = List.of(
                item(0, "Lead", videoId),
                item(1, "Slide", imageId),
                item(2, "Link https://ahem.test", null));
        return insertPublication(items, aiGenerated);
    }

    private UUID insertSingleItem(UUID mediaId, String text, boolean aiGenerated) {
        return insertPublication(List.of(item(0, text, mediaId)), aiGenerated);
    }

    private static PublicationItem item(int position, String text, UUID mediaId) {
        List<PublicationItemMedia> media = mediaId == null ? List.of()
                : List.of(new PublicationItemMedia(mediaId, 0, MediaRole.PRIMARY));
        return new PublicationItem(UUID.randomUUID(), position, null, text, media);
    }

    private UUID insertPublication(List<PublicationItem> items, boolean aiGenerated) {
        UUID pubId = UUID.randomUUID();
        Publication draft = Publication.draft(pubId, Owners.admin(), null, accountId, PublicationFormat.X_THREAD, aiGenerated,
                items,
                T0);
        draft = draft.withEstimatedCost(xCostEstimator.estimateThread(items), T0).scheduledFor(T0, T0);
        draft = draft.transitionTo(PublicationStatus.SCHEDULED, T0).transitionTo(PublicationStatus.APPROVED, T0);
        publications.save(draft);
        return pubId;
    }

    private UUID uploadVideo() {
        byte[] bytes = MediaFixtures.mp4Header(640, 360, 1000, 5000);
        return mediaService.upload(Owners.admin(), new ByteArrayInputStream(bytes), "clip.mp4").asset().id();
    }

    private UUID uploadImage() {
        byte[] bytes = MediaFixtures.png(64, 64, new byte[0]);
        return mediaService.upload(Owners.admin(), new ByteArrayInputStream(bytes), "slide.png").asset().id();
    }

    private UUID seedAccount() {
        UUID id = UUID.randomUUID();
        accounts.save(new SocialAccount(id, Owners.admin(), Network.X, "user-1", "@publisher", "Publisher",
                AccountStatus.ACTIVE, T0, T0));
        vault.store(id, CredentialKind.ACCESS_TOKEN, Secret.of(ACCESS), T0.plus(Duration.ofHours(2)));
        vault.store(id, CredentialKind.REFRESH_TOKEN, Secret.of("refresh-token"), T0.plus(Duration.ofDays(30)));
        return id;
    }

    private void stubTokenRefresh() {
        wiremock.register(post(urlEqualTo("/2/oauth2/token"))
                .withBasicAuth(OAuthTestResource.X_CLIENT_ID, OAuthTestResource.X_CLIENT_SECRET)
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"access_token":"rotated-access","expires_in":7200,
                                 "refresh_token":"rotated-refresh","refresh_token_expires_in":2592000}
                                """)));
    }

    private void stubMediaPipeline() {
        wiremock.register(post(urlPathEqualTo("/2/media/upload/initialize"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("{\"data\":{\"id\":\""
                                + mediaCounter.incrementAndGet()
                                + "\",\"media_key\":\"mk\",\"expires_after_secs\":86400}}")));
        wiremock.register(post(urlMatching("/2/media/upload/.*/append"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("{}")));
        wiremock.register(post(urlMatching("/2/media/upload/.*/finalize"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("{\"data\":{\"id\":\"9001\",\"media_key\":\"mk\",\"expires_after_secs\":86400}}")));
    }

    private void stubTweetCreate() {
        wiremock.register(post(urlPathEqualTo("/2/tweets")).inScenario("tweets").whenScenarioStateIs("Started")
                .willSetStateTo("tweet-2")
                .willReturn(tweetResponse(1001)));
        wiremock.register(post(urlPathEqualTo("/2/tweets")).inScenario("tweets").whenScenarioStateIs("tweet-2")
                .willSetStateTo("tweet-3")
                .willReturn(tweetResponse(1002)));
        wiremock.register(post(urlPathEqualTo("/2/tweets")).inScenario("tweets").whenScenarioStateIs("tweet-3")
                .willReturn(tweetResponse(1003)));
    }

    private static com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder tweetResponse(int id) {
        return aResponse().withStatus(201).withHeader("Content-Type", "application/json")
                .withBody("{\"data\":{\"id\":\"" + id + "\",\"text\":\"tweet\"}}");
    }

    private void stubTimelineLookup(String body) {
        wiremock.register(get(urlPathMatching("/2/users/.*/tweets"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody(body == null ? "{\"data\":[]}" : body)));
    }

    private void deleteAccountData(UUID id) {
        QuarkusTransaction.requiringNew().run(() -> {
            entityManager.createNativeQuery("delete from publication where account_id = :id").setParameter("id", id)
                    .executeUpdate();
            entityManager.createNativeQuery("delete from credential where account_id = :id").setParameter("id", id)
                    .executeUpdate();
            entityManager.createNativeQuery("delete from social_account where id = :id").setParameter("id", id)
                    .executeUpdate();
        });
    }

    public static class XPublisherProfile implements QuarkusTestProfile {

        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of(
                    "quarkus.arc.exclude-types",
                    "dev.omatheusmesmo.ahem.support.FakePublisher,dev.omatheusmesmo.ahem.support.FakeOAuthProvider,dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramOAuthProvider,dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramAccountHealthEnricher",
                    "ahem.networks.x.monthly-budget", "50.00",
                    "ahem.scheduler.max-waits", "5");
        }
    }
}
