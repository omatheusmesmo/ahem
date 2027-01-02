package dev.omatheusmesmo.ahem.adapter.out.network.youtube;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.containing;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.put;
import static com.github.tomakehurst.wiremock.client.WireMock.putRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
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
import com.github.tomakehurst.wiremock.stubbing.Scenario;

import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.application.media.MediaService;
import dev.omatheusmesmo.ahem.application.network.youtube.YouTubeQuotaBucket;
import dev.omatheusmesmo.ahem.application.network.youtube.YouTubeQuotaClock;
import dev.omatheusmesmo.ahem.application.oauth.AccountHealth;
import dev.omatheusmesmo.ahem.application.oauth.AccountService;
import dev.omatheusmesmo.ahem.application.oauth.NetworkClientSettings;
import dev.omatheusmesmo.ahem.application.oauth.NetworkClientSettings.ResolvedClientCredentials;
import dev.omatheusmesmo.ahem.application.oauth.OAuthConfig;
import dev.omatheusmesmo.ahem.application.oauth.OAuthIdentity;
import dev.omatheusmesmo.ahem.application.oauth.OAuthProviderException;
import dev.omatheusmesmo.ahem.application.oauth.OAuthTokens;
import dev.omatheusmesmo.ahem.application.port.CredentialVault;
import dev.omatheusmesmo.ahem.application.port.PublicationRepository;
import dev.omatheusmesmo.ahem.application.port.PublicationStepRepository;
import dev.omatheusmesmo.ahem.application.port.SocialAccountRepository;
import dev.omatheusmesmo.ahem.application.port.YouTubeQuotaRepository;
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
import dev.omatheusmesmo.ahem.support.ApiKeys;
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
import io.restassured.http.ContentType;

@AcrossOwners
@QuarkusTest
@QuarkusTestResource(OAuthTestResource.class)
@ConnectWireMock(restClient = "google-oauth")
@ConnectWireMock(restClient = "youtube-api")
@TestProfile(YouTubePublisherTest.YouTubeProfile.class)
class YouTubePublisherTest {

    private static final Instant T0 = Instant.parse("2026-12-17T18:00:00Z");
    private static final String CHANNEL_ID = "UC_ahem_test_channel";
    private static final String ACCESS = "yt-access-token";
    private static final String REFRESH = "yt-refresh-token";
    private static final String SESSION_PATH = "/upload/youtube/v3/resumable-session-1";
    private static final String SESSION_URI = "https://youtube.googleapis.com" + SESSION_PATH;
    private static final int CHUNK_SIZE = 262_144;

    WireMock wiremock;

    @Inject
    YouTubeOAuthProvider oauthProvider;

    @Inject
    OAuthConfig oauthConfig;

    @Inject
    PublicationDispatcher dispatcher;

    @Inject
    PublicationRepository publications;

    @Inject
    PublicationStepRepository steps;

    @Inject
    AccountService accountService;

    @Inject
    SocialAccountRepository accounts;

    @Inject
    CredentialVault vault;

    @Inject
    YouTubeQuotaRepository quota;

    @Inject
    MediaService mediaService;

    @Inject
    MutableClock clock;

    @Inject
    EntityManager entityManager;

    private UUID accountId;

    @BeforeEach
    void setUp() {
        wiremock.resetMappings();
        wiremock.resetRequests();
        wiremock.resetScenarios();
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
    void shortUploadOmitsUnsetMadeForKidsOpensTaskAndRecordsQuota() throws IOException {
        UUID videoId = uploadVideo(MediaFixtures.mp4Header(1080, 1920, 1000, 15_000), "short.mp4");
        stubSessionStart("short-vid-1");
        stubUploadComplete("short-vid-1");
        stubVerify("short-vid-1", "public", "succeeded");

        UUID pubId = insertPublication(PublicationFormat.YOUTUBE_SHORT, "Daily Short", "Plain description", false,
                null, videoId, null);
        assertEquals(1, dispatcher.dispatchDue("yt-worker"));

        wiremock.verify(1, postRequestedFor(urlPathEqualTo("/upload/youtube/v3/videos"))
                .withQueryParam("uploadType", equalTo("resumable"))
                .withQueryParam("part", equalTo("snippet,status,paidProductPlacementDetails"))
                .withRequestBody(containing("\"title\":\"Daily Short\""))
                .withRequestBody(containing("\"hasPaidProductPlacement\":false"))
                .withRequestBody(containing("\"privacyStatus\":\"public\""))
                .withRequestBody(WireMock.notMatching("(?s).*selfDeclaredMadeForKids.*"))
                .withRequestBody(WireMock.notMatching("(?s).*containsSyntheticMedia.*"))
                .withRequestBody(WireMock.notMatching("(?s).*#Shorts.*")));

        Publication published = publications.findByIdAcrossOwners(pubId).orElseThrow();
        assertEquals(PublicationStatus.PUBLISHED, published.status());
        assertEquals("short-vid-1", published.externalId());
        assertEquals("https://www.youtube.com/shorts/short-vid-1", published.permalink());

        List<String> taskKinds = manualTaskKinds(pubId);
        assertEquals(List.of("YOUTUBE_MADE_FOR_KIDS"), taskKinds);

        LocalDate today = YouTubeQuotaClock.quotaDate(T0);
        assertEquals(1, quota.usageForAcrossOwners(accountId, today, YouTubeQuotaBucket.UPLOADS));
        assertEquals(1, quota.usageForAcrossOwners(accountId, today, YouTubeQuotaBucket.GENERAL));

        AccountHealth health = accountService.health(Owners.admin(), PageRequest.first(100)).stream()
                .filter(row -> row.account().id().equals(accountId))
                .findFirst()
                .orElseThrow();
        assertEquals(1, health.publishingQuotaUsed());
        assertEquals(100, health.publishingQuotaLimit());
        assertTrue(health.permissionHint().contains("90 consecutive days"));
    }

    @Test
    void longVideoWithThumbnailChaptersAndExplicitFlags() throws IOException {
        UUID videoId = uploadVideo(MediaFixtures.mp4Header(1920, 1080, 1000, 120_000), "long.mp4");
        UUID thumbId = uploadPng("thumb.png", 1280, 720);
        String description = "00:00 Intro\n01:00 Deep dive\n02:00 Summary";
        stubSessionStart("long-vid-1");
        stubUploadComplete("long-vid-1");
        stubVerify("long-vid-1", "public", "succeeded");
        wiremock.register(post(urlPathEqualTo("/upload/youtube/v3/thumbnails/set"))
                .withQueryParam("videoId", equalTo("long-vid-1"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("{\"items\":[]}")));

        UUID pubId = insertPublication(PublicationFormat.YOUTUBE_VIDEO, "Deep Dive Episode", description, true, false,
                videoId, thumbId);
        assertEquals(1, dispatcher.dispatchDue("yt-worker"));

        wiremock.verify(1, postRequestedFor(urlPathEqualTo("/upload/youtube/v3/videos"))
                .withRequestBody(containing("\"containsSyntheticMedia\":true"))
                .withRequestBody(containing("\"selfDeclaredMadeForKids\":false"))
                .withRequestBody(containing("\"hasPaidProductPlacement\":false"))
                .withRequestBody(containing("00:00 Intro")));
        wiremock.verify(1, postRequestedFor(urlPathEqualTo("/upload/youtube/v3/thumbnails/set"))
                .withQueryParam("videoId", equalTo("long-vid-1")));

        Publication published = publications.findByIdAcrossOwners(pubId).orElseThrow();
        assertEquals(PublicationStatus.PUBLISHED, published.status());
        assertEquals("https://www.youtube.com/watch?v=long-vid-1", published.permalink());
        assertTrue(manualTaskKinds(pubId).isEmpty());

        LocalDate today = YouTubeQuotaClock.quotaDate(T0);
        assertEquals(1, quota.usageForAcrossOwners(accountId, today, YouTubeQuotaBucket.UPLOADS));
        assertEquals(51, quota.usageForAcrossOwners(accountId, today, YouTubeQuotaBucket.GENERAL));
    }

    @Test
    void interruptedUploadResumesFromCommittedOffset() throws IOException {
        byte[] payload = sizedMp4(CHUNK_SIZE * 2);
        UUID videoId = uploadVideo(payload, "resumable.mp4");
        stubSessionStart("resumed-vid-1");
        wiremock.register(put(urlPathEqualTo(SESSION_PATH)).inScenario("resume")
                .whenScenarioStateIs(Scenario.STARTED)
                .withHeader("Content-Range", equalTo("bytes 0-" + (CHUNK_SIZE - 1) + "/" + payload.length))
                .willSetStateTo("interrupted")
                .willReturn(aResponse().withStatus(503)));
        wiremock.register(put(urlPathEqualTo(SESSION_PATH)).inScenario("resume")
                .whenScenarioStateIs("interrupted")
                .withHeader("Content-Range", equalTo("bytes */" + payload.length))
                .willSetStateTo("resumed")
                .willReturn(aResponse().withStatus(308)
                        .withHeader("Range", "bytes=0-" + (CHUNK_SIZE - 1))));
        wiremock.register(put(urlPathEqualTo(SESSION_PATH)).inScenario("resume")
                .whenScenarioStateIs("resumed")
                .withHeader("Content-Range",
                        equalTo("bytes " + CHUNK_SIZE + "-" + (payload.length - 1) + "/" + payload.length))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("{\"id\":\"resumed-vid-1\"}")));
        stubVerify("resumed-vid-1", "public", "succeeded");

        UUID pubId = insertPublication(PublicationFormat.YOUTUBE_SHORT, "Resumed Short", "Desc", false, false,
                videoId, null);
        assertEquals(1, dispatcher.dispatchDue("yt-worker"));

        PublicationStep uploadStep = steps.findByPublication(Owners.admin(), pubId).stream()
                .filter(s -> YouTubeStepAction.UPLOAD_BYTES.equals(s.action()))
                .findFirst()
                .orElseThrow();
        assertEquals(PublicationStepStatus.WAITING, uploadStep.status());
        assertEquals(1, uploadStep.attempts());

        clock.advance(Duration.ofMinutes(1));
        assertEquals(1, dispatcher.dispatchDue("yt-worker"));

        wiremock.verify(1, putRequestedFor(urlPathEqualTo(SESSION_PATH))
                .withHeader("Content-Range", equalTo("bytes */" + payload.length)));
        wiremock.verify(1, putRequestedFor(urlPathEqualTo(SESSION_PATH))
                .withHeader("Content-Range",
                        equalTo("bytes " + CHUNK_SIZE + "-" + (payload.length - 1) + "/" + payload.length)));
        assertEquals(PublicationStatus.PUBLISHED, publications.findByIdAcrossOwners(pubId).orElseThrow().status());
    }

    @Test
    void verifyDetectsUnexpectedPrivateStatusNeutrally() throws IOException {
        UUID videoId = uploadVideo(MediaFixtures.mp4Header(1080, 1920, 1000, 15_000), "privacy.mp4");
        stubSessionStart("priv-vid-1");
        stubUploadComplete("priv-vid-1");
        stubVerify("priv-vid-1", "private", "succeeded");

        UUID pubId = insertPublication(PublicationFormat.YOUTUBE_SHORT, "Privacy Check", "Desc", false, false,
                videoId, null);
        assertEquals(1, dispatcher.dispatchDue("yt-worker"));

        Publication checked = publications.findByIdAcrossOwners(pubId).orElseThrow();
        assertEquals(PublicationStatus.NEEDS_ATTENTION, checked.status());
        assertTrue(checked.failureReason().contains("channel or account settings")
                || checked.failureReason().contains("Channel or account settings"));
        assertFalse(checked.failureReason().toLowerCase().contains("audit"));
    }

    @Test
    void quotaExceededSchedulesRetryAfterNextPacificMidnight() throws IOException {
        UUID videoId = uploadVideo(MediaFixtures.mp4Header(1080, 1920, 1000, 15_000), "quota.mp4");
        wiremock.register(post(urlPathEqualTo("/upload/youtube/v3/videos"))
                .willReturn(aResponse().withStatus(403).withHeader("Content-Type", "application/json")
                        .withBody("{\"error\":{\"code\":403,\"message\":\"Quota exceeded\","
                                + "\"errors\":[{\"reason\":\"quotaExceeded\"}]}}")));

        UUID pubId = insertPublication(PublicationFormat.YOUTUBE_SHORT, "Quota Video", "Desc", false, false,
                videoId, null);
        assertEquals(1, dispatcher.dispatchDue("yt-worker"));

        PublicationStep start = steps.findByPublication(Owners.admin(), pubId).getFirst();
        assertEquals(PublicationStepStatus.WAITING, start.status());
        Instant expectedRetry = T0.plus(YouTubeQuotaClock.untilNextPacificMidnight(T0));
        assertEquals(expectedRetry, start.nextAttemptAt());
    }

    @Test
    void duplicateRejectionFailsImmediatelyWithoutRetry() throws IOException {
        UUID videoId = uploadVideo(MediaFixtures.mp4Header(1080, 1920, 1000, 15_000), "dup.mp4");
        wiremock.register(post(urlPathEqualTo("/upload/youtube/v3/videos"))
                .willReturn(aResponse().withStatus(403).withHeader("Content-Type", "application/json")
                        .withBody("{\"error\":{\"code\":403,\"message\":\"Duplicate video\","
                                + "\"errors\":[{\"reason\":\"duplicate\"}]}}")));

        UUID pubId = insertPublication(PublicationFormat.YOUTUBE_SHORT, "Duplicate Video", "Desc", false, false,
                videoId, null);
        assertEquals(1, dispatcher.dispatchDue("yt-worker"));

        Publication failed = publications.findByIdAcrossOwners(pubId).orElseThrow();
        assertEquals(PublicationStatus.FAILED, failed.status());
        wiremock.verify(1, postRequestedFor(urlPathEqualTo("/upload/youtube/v3/videos")));
    }

    @Test
    void storedDescriptionWithAngleBracketsFailsWithoutCallingApi() throws IOException {
        UUID videoId = uploadVideo(MediaFixtures.mp4Header(1080, 1920, 1000, 15_000), "brackets.mp4");

        UUID pubId = insertPublication(PublicationFormat.YOUTUBE_SHORT, "Bracket Video", "Instance<T>", false, false,
                videoId, null);
        assertEquals(1, dispatcher.dispatchDue("yt-worker"));

        Publication failed = publications.findByIdAcrossOwners(pubId).orElseThrow();
        assertEquals(PublicationStatus.FAILED, failed.status());
        assertEquals("YouTube description cannot contain '<' or '>'", failed.failureReason());
        wiremock.verify(0, postRequestedFor(urlPathEqualTo("/upload/youtube/v3/videos")));
    }

    @Test
    void dailyUploadCapStopsPublishingWithoutCallingApi() throws IOException {
        LocalDate today = YouTubeQuotaClock.quotaDate(T0);
        quota.recordUsage(accountId, today, YouTubeQuotaBucket.UPLOADS, 5, T0);
        UUID videoId = uploadVideo(MediaFixtures.mp4Header(1080, 1920, 1000, 15_000), "cap.mp4");

        UUID pubId = insertPublication(PublicationFormat.YOUTUBE_SHORT, "Capped Video", "Desc", false, false,
                videoId, null);
        assertEquals(1, dispatcher.dispatchDue("yt-worker"));

        Publication capped = publications.findByIdAcrossOwners(pubId).orElseThrow();
        assertEquals(PublicationStatus.NEEDS_ATTENTION, capped.status());
        wiremock.verify(0, postRequestedFor(urlPathEqualTo("/upload/youtube/v3/videos")));
    }

    private ResolvedClientCredentials client() {
        return NetworkClientSettings.requireConfigured(oauthConfig, Network.YOUTUBE);
    }

    @Test
    void oauthFlowRefreshInvalidGrantAndDisconnectRevokePurge() {
        URI authUri = oauthProvider.authorizationUri(client(), "state-1", "challenge-1",
                URI.create("http://localhost:8080/oauth/callback/youtube"));
        assertTrue(authUri.toString().contains("access_type=offline"));
        assertTrue(authUri.toString().contains("prompt=consent"));

        wiremock.register(post(urlPathEqualTo("/token"))
                .withRequestBody(containing("grant_type=authorization_code"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("{\"access_token\":\"new-yt-access\",\"expires_in\":3600,"
                                + "\"refresh_token\":\"new-yt-refresh\"}")));
        OAuthTokens tokens = oauthProvider.exchangeCode(client(), "code-1", "verifier-1",
                URI.create("http://localhost:8080/oauth/callback/youtube"));
        assertEquals("new-yt-access", tokens.accessToken().reveal());
        assertEquals("new-yt-refresh", tokens.refreshToken().reveal());

        wiremock.register(get(urlPathEqualTo("/youtube/v3/channels"))
                .withQueryParam("part", equalTo("snippet"))
                .withQueryParam("mine", equalTo("true"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("{\"items\":[{\"id\":\"UC_xyz\",\"snippet\":{\"title\":\"Ahem Channel\","
                                + "\"customUrl\":\"@ahemchannel\"}}]}")));
        OAuthIdentity identity = oauthProvider.fetchIdentity(tokens.accessToken());
        assertEquals("UC_xyz", identity.externalId());
        assertEquals("@ahemchannel", identity.handle());
        wiremock.verify(1, getRequestedFor(urlPathEqualTo("/youtube/v3/channels")));

        wiremock.register(post(urlPathEqualTo("/token"))
                .withRequestBody(containing("grant_type=refresh_token"))
                .willReturn(aResponse().withStatus(400).withHeader("Content-Type", "application/json")
                        .withBody("{\"error\":\"invalid_grant\"}")));
        OAuthProviderException refreshError = assertThrows(OAuthProviderException.class,
                () -> oauthProvider.refresh(client(), Secret.of(REFRESH)));
        assertTrue(refreshError.getMessage().contains("Testing status"));
        assertTrue(refreshError.getMessage().contains("Personal user type"));

        LocalDate today = YouTubeQuotaClock.quotaDate(T0);
        quota.recordUsage(accountId, today, YouTubeQuotaBucket.UPLOADS, 2, T0);
        wiremock.register(post(urlPathEqualTo("/revoke"))
                .withRequestBody(containing("token=" + REFRESH))
                .willReturn(aResponse().withStatus(200)));

        UUID deletedId = accountId;
        assertTrue(accountService.delete(Owners.admin(), deletedId));
        accountId = null;

        wiremock.verify(1, postRequestedFor(urlPathEqualTo("/revoke"))
                .withRequestBody(containing("token=" + REFRESH)));
        assertTrue(accounts.findById(Owners.admin(), deletedId).isEmpty());
        assertTrue(vault.read(deletedId, CredentialKind.ACCESS_TOKEN).isEmpty());
        assertTrue(vault.read(deletedId, CredentialKind.REFRESH_TOKEN).isEmpty());
        assertEquals(0, quota.usageForAcrossOwners(deletedId, today, YouTubeQuotaBucket.UPLOADS));
    }

    @Test
    void apiRejectsOverlongTitleAndDescriptionWithoutTruncation() throws IOException {
        UUID videoId = uploadVideo(MediaFixtures.mp4Header(1080, 1920, 1000, 15_000), "limits.mp4");
        String title101 = "a".repeat(101);
        String desc5001 = "b".repeat(5001);

        ApiKeys.withKey(ApiKeys.secretWith("editor"))
                .contentType(ContentType.JSON)
                .body(Map.of(
                        "accountId", accountId,
                        "format", "YOUTUBE_SHORT",
                        "madeForKids", false,
                        "items", List.of(Map.of(
                                "position", 0,
                                "title", title101,
                                "text", "Valid description",
                                "media", List.of(Map.of(
                                        "mediaAssetId", videoId,
                                        "position", 0,
                                        "role", "PRIMARY"))))))
                .when().post("/api/v1/publications")
                .then()
                .statusCode(422)
                .contentType("application/problem+json");

        ApiKeys.withKey(ApiKeys.secretWith("editor"))
                .contentType(ContentType.JSON)
                .body(Map.of(
                        "accountId", accountId,
                        "format", "YOUTUBE_SHORT",
                        "madeForKids", false,
                        "items", List.of(Map.of(
                                "position", 0,
                                "title", "Valid title",
                                "text", desc5001,
                                "media", List.of(Map.of(
                                        "mediaAssetId", videoId,
                                        "position", 0,
                                        "role", "PRIMARY"))))))
                .when().post("/api/v1/publications")
                .then()
                .statusCode(422)
                .contentType("application/problem+json");
    }

    private void stubSessionStart(String videoId) {
        assertNotNull(videoId);
        wiremock.register(post(urlPathEqualTo("/upload/youtube/v3/videos"))
                .willReturn(aResponse().withStatus(200).withHeader("Location", SESSION_URI)));
    }

    private void stubUploadComplete(String videoId) {
        wiremock.register(put(urlPathEqualTo(SESSION_PATH))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("{\"id\":\"" + videoId + "\"}")));
    }

    private void stubVerify(String videoId, String privacy, String processingStatus) {
        wiremock.register(get(urlPathEqualTo("/youtube/v3/videos"))
                .withQueryParam("part", equalTo("status,processingDetails"))
                .withQueryParam("id", equalTo(videoId))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"items":[{"id":"%s","status":{"uploadStatus":"processed","privacyStatus":"%s"},
                                "processingDetails":{"processingStatus":"%s"}}]}
                                """.formatted(videoId, privacy, processingStatus))));
    }

    private UUID uploadVideo(byte[] bytes, String filename) throws IOException {
        return mediaService.upload(Owners.admin(), new ByteArrayInputStream(bytes), filename).asset().id();
    }

    private UUID uploadPng(String filename, int width, int height) throws IOException {
        byte[] bytes = MediaFixtures.png(width, height, UUID.randomUUID().toString().getBytes());
        return mediaService.upload(Owners.admin(), new ByteArrayInputStream(bytes), filename).asset().id();
    }

    private byte[] sizedMp4(int size) {
        byte[] header = MediaFixtures.mp4Header(1080, 1920, 1000, 15_000);
        byte[] payload = new byte[size];
        System.arraycopy(header, 0, payload, 0, Math.min(header.length, payload.length));
        return payload;
    }

    private UUID insertPublication(
            PublicationFormat format,
            String title,
            String description,
            boolean aiGenerated,
            Boolean madeForKids,
            UUID videoId,
            UUID thumbnailId) {
        UUID pubId = UUID.randomUUID();
        List<PublicationItemMedia> media = thumbnailId == null
                ? List.of(new PublicationItemMedia(videoId, 0, MediaRole.PRIMARY))
                : List.of(
                        new PublicationItemMedia(videoId, 0, MediaRole.PRIMARY),
                        new PublicationItemMedia(thumbnailId, 1, MediaRole.THUMBNAIL));
        PublicationItem item = new PublicationItem(UUID.randomUUID(), 0, title, description, media);
        Publication draft = Publication.draft(pubId, Owners.admin(), null, accountId, format, aiGenerated, List.of(item), T0);
        if (madeForKids != null) {
            draft = draft.withMadeForKids(madeForKids, T0);
        }
        draft = draft.scheduledFor(T0, T0)
                .transitionTo(PublicationStatus.SCHEDULED, T0)
                .transitionTo(PublicationStatus.APPROVED, T0);
        publications.save(draft);
        return pubId;
    }

    private List<String> manualTaskKinds(UUID pubId) {
        List<?> kinds = QuarkusTransaction.requiringNew().call(() -> entityManager
                .createNativeQuery("select kind from manual_task where publication_id = :id")
                .setParameter("id", pubId)
                .getResultList());
        return kinds.stream().map(String.class::cast).toList();
    }

    private UUID seedAccount() {
        UUID id = UUID.randomUUID();
        accounts.save(new SocialAccount(id, Owners.admin(), Network.YOUTUBE, CHANNEL_ID + "-" + id, "@ahem", "Ahem",
                AccountStatus.ACTIVE, T0, T0));
        vault.store(id, CredentialKind.ACCESS_TOKEN, Secret.of(ACCESS), T0.plus(Duration.ofHours(1)));
        vault.store(id, CredentialKind.REFRESH_TOKEN, Secret.of(REFRESH), null);
        return id;
    }

    private void deleteAccountData(UUID id) {
        QuarkusTransaction.requiringNew().run(() -> {
            entityManager.createNativeQuery(
                    "delete from manual_task where publication_id in (select id from publication where account_id = :id)")
                    .setParameter("id", id)
                    .executeUpdate();
            entityManager.createNativeQuery("delete from publication where account_id = :id")
                    .setParameter("id", id)
                    .executeUpdate();
            entityManager.createNativeQuery("delete from youtube_quota_usage where account_id = :id")
                    .setParameter("id", id)
                    .executeUpdate();
            entityManager.createNativeQuery("delete from credential where account_id = :id")
                    .setParameter("id", id)
                    .executeUpdate();
            entityManager.createNativeQuery("delete from social_account where id = :id")
                    .setParameter("id", id)
                    .executeUpdate();
        });
    }

    public static final class YouTubeProfile implements QuarkusTestProfile {

        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of(
                    "quarkus.arc.exclude-types",
                    "dev.omatheusmesmo.ahem.adapter.out.network.x.XOAuthProvider,dev.omatheusmesmo.ahem.adapter.out.network.x.XPublisher,dev.omatheusmesmo.ahem.adapter.out.network.linkedin.LinkedInOAuthProvider,dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramOAuthProvider,dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramAccountHealthEnricher,dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramCarouselPublisher",
                    "ahem.networks.youtube.enabled", "true",
                    "ahem.networks.youtube.client-id", "fake-google-client",
                    "ahem.networks.youtube.client-secret", "fake-google-secret",
                    "ahem.networks.youtube.chunk-size-bytes", String.valueOf(CHUNK_SIZE),
                    "ahem.networks.youtube.daily-cap", "5");
        }
    }
}
