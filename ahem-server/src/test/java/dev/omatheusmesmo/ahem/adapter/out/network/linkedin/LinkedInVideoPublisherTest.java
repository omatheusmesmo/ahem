package dev.omatheusmesmo.ahem.adapter.out.network.linkedin;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.containing;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.put;
import static com.github.tomakehurst.wiremock.client.WireMock.putRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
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
import org.junit.jupiter.api.io.TempDir;

import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.stubbing.Scenario;

import dev.omatheusmesmo.ahem.application.media.MediaService;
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
@ConnectWireMock(restClient = "linkedin-api")
@ConnectWireMock(restClient = "linkedin-upload")
@TestProfile(LinkedInVideoPublisherTest.LinkedInVideoProfile.class)
class LinkedInVideoPublisherTest {

    private static final Instant T0 = Instant.parse("2026-12-17T10:00:00Z");
    private static final String ACCESS = "linkedin-video-access";
    private static final String PERSON_URN = "urn:li:person:video-subject";
    private static final String VIDEO_URN = "urn:li:video:vid-1";
    private static final String POST_URN = "urn:li:share:video-post-1";
    private static final long PART = 4_194_304L;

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
    void threePartUploadFinalizesAndPublishes() throws IOException {
        long size = PART * 3;
        UUID videoId = uploadSizedVideo(size);
        stubInitializeUpload(size, 3);
        stubPartUploads(3);
        stubFinalize();
        stubVideoProcessingAvailable();
        stubCreatePost();

        UUID pubId = insertVideoPost(videoId, "Native clip");
        assertEquals(1, dispatcher.dispatchDue("li-video"));

        wiremock.verify(3, putRequestedFor(urlPathMatching("/upload/video-part/.*")));
        wiremock.verify(1, postRequestedFor(urlPathEqualTo("/rest/videos"))
                .withQueryParam("action", equalTo("finalizeUpload"))
                .withRequestBody(containing("etag-0"))
                .withRequestBody(containing("etag-2")));
        wiremock.verify(1, getRequestedFor(urlEqualTo("/rest/videos/urn%3Ali%3Avideo%3Avid-1")));

        Publication published = publications.findByIdAcrossOwners(pubId).orElseThrow();
        assertEquals(PublicationStatus.PUBLISHED, published.status());
        assertEquals(POST_URN, published.externalId());
    }

    @Test
    void resumeAfterSecondPartUploadsOnlyThird() throws IOException {
        long size = PART * 3;
        UUID videoId = uploadSizedVideo(size);
        UUID pubId = insertVideoPost(videoId, "Resume");
        stubPartUploads(3);
        stubFinalize();
        stubVideoProcessingAvailable();
        stubCreatePost();

        String session = sessionJson(size, videoId, 3);
        beginPublishing(pubId, List.of(
                PublicationStep.pending(UUID.randomUUID(), pubId, 0, "init-video", T0)
                        .markDone(VIDEO_URN, session, T0),
                PublicationStep.pending(UUID.randomUUID(), pubId, 1, "upload-part:0", T0)
                        .markDone("etag-0", null, T0),
                PublicationStep.pending(UUID.randomUUID(), pubId, 2, "upload-part:1", T0)
                        .markDone("etag-1", null, T0),
                PublicationStep.pending(UUID.randomUUID(), pubId, 3, "upload-part:2", T0),
                PublicationStep.pending(UUID.randomUUID(), pubId, 4, "finalize-video", T0),
                PublicationStep.pending(UUID.randomUUID(), pubId, 5, "poll-video", T0),
                PublicationStep.pending(UUID.randomUUID(), pubId, 6, "create-post", T0)));

        assertEquals(1, dispatcher.dispatchDue("li-video"));

        wiremock.verify(0, postRequestedFor(urlPathEqualTo("/rest/videos"))
                .withQueryParam("action", equalTo("initializeUpload")));
        wiremock.verify(1, putRequestedFor(urlPathEqualTo("/upload/video-part/2")));
        wiremock.verify(0, putRequestedFor(urlPathEqualTo("/upload/video-part/0")));
    }

    @Test
    void expiredPartUrlReinitializesOnce() throws IOException {
        long size = PART * 2;
        UUID videoId = uploadSizedVideo(size);
        UUID pubId = insertVideoPost(videoId, "Expire");
        stubInitializeUpload(size, 2);
        wiremock.register(put(urlPathEqualTo("/upload/video-part/0"))
                .willReturn(aResponse().withStatus(200).withHeader("ETag", "\"etag-0\"")));
        wiremock.register(put(urlPathEqualTo("/upload/video-part/1")).inScenario("expire")
                .whenScenarioStateIs(Scenario.STARTED)
                .willSetStateTo("second-init")
                .willReturn(aResponse().withStatus(401)));
        wiremock.register(put(urlPathEqualTo("/upload/video-part/0")).inScenario("expire")
                .whenScenarioStateIs("second-init")
                .willReturn(aResponse().withStatus(200).withHeader("ETag", "\"etag-0b\"")));
        wiremock.register(put(urlPathEqualTo("/upload/video-part/1")).inScenario("expire")
                .whenScenarioStateIs("second-init")
                .willReturn(aResponse().withStatus(200).withHeader("ETag", "\"etag-1b\"")));
        stubFinalize();
        stubVideoProcessingAvailable();
        stubCreatePost();

        assertEquals(1, dispatcher.dispatchDue("li-video"));

        wiremock.verify(2, postRequestedFor(urlPathEqualTo("/rest/videos"))
                .withQueryParam("action", equalTo("initializeUpload")));
        assertEquals(PublicationStatus.PUBLISHED, publications.findByIdAcrossOwners(pubId).orElseThrow().status());
    }

    @Test
    void processingPollsTwiceBeforeAvailable(@TempDir Path temp) throws IOException {
        long size = PART;
        UUID videoId = uploadSizedVideo(size);
        stubInitializeUpload(size, 1);
        stubPartUploads(1);
        stubFinalize();
        wiremock.register(com.github.tomakehurst.wiremock.client.WireMock.get(urlPathMatching("/rest/videos/.*"))
                .inScenario("poll")
                .whenScenarioStateIs(Scenario.STARTED)
                .willSetStateTo("second")
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("{\"status\":\"PROCESSING\"}")));
        wiremock.register(com.github.tomakehurst.wiremock.client.WireMock.get(urlPathMatching("/rest/videos/.*"))
                .inScenario("poll")
                .whenScenarioStateIs("second")
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("{\"status\":\"AVAILABLE\"}")));
        stubCreatePost();

        UUID pubId = insertVideoPost(videoId, "Poll");
        assertEquals(1, dispatcher.dispatchDue("li-video"));

        PublicationStep poll = steps.findByPublication(Owners.admin(), pubId).stream()
                .filter(step -> "poll-video".equals(step.action()))
                .findFirst()
                .orElseThrow();
        assertEquals(PublicationStepStatus.WAITING, poll.status());

        clock.advance(Duration.ofSeconds(3));
        assertEquals(1, dispatcher.dispatchDue("li-video"));
        assertEquals(PublicationStatus.PUBLISHED, publications.findByIdAcrossOwners(pubId).orElseThrow().status());
    }

    @Test
    void processingFailureMarksPublicationFailed() throws IOException {
        long size = PART;
        UUID videoId = uploadSizedVideo(size);
        stubInitializeUpload(size, 1);
        stubPartUploads(1);
        stubFinalize();
        wiremock.register(com.github.tomakehurst.wiremock.client.WireMock.get(urlPathMatching("/rest/videos/.*"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("{\"status\":\"PROCESSING_FAILED\",\"processingFailureReason\":\"codec\"}")));

        UUID pubId = insertVideoPost(videoId, "Fail");
        dispatcher.dispatchDue("li-video");
        assertEquals(PublicationStatus.FAILED, publications.findByIdAcrossOwners(pubId).orElseThrow().status());
    }

    @Test
    void largeFixtureCompletesWithoutLoadingWholeFileIntoHeap(@TempDir Path temp) throws Exception {
        Path large = temp.resolve("large.bin");
        try (var channel = java.nio.channels.FileChannel.open(large,
                java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.WRITE)) {
            channel.truncate(200L * 1024 * 1024);
        }
        long size = Files.size(large);
        byte[] header = MediaFixtures.mp4Header(640, 360, 1000, 1024);
        Files.write(large, header);

        UUID videoId = mediaService.upload(Owners.admin(), Files.newInputStream(large), "large.mp4").asset().id();
        int parts = (int) ((size + PART - 1) / PART);
        stubInitializeUpload(size, parts);
        stubPartUploads(parts);
        stubFinalize();
        stubVideoProcessingAvailable();
        stubCreatePost();

        long heapBefore = usedHeap();
        UUID pubId = insertVideoPost(videoId, "Large");
        assertEquals(1, dispatcher.dispatchDue("li-video"));
        long heapAfter = usedHeap();

        assertEquals(PublicationStatus.PUBLISHED, publications.findByIdAcrossOwners(pubId).orElseThrow().status());
        assertTrue(heapAfter - heapBefore < 64 * 1024 * 1024,
                "heap growth should stay bounded, delta=" + (heapAfter - heapBefore));
    }

    private static long usedHeap() {
        Runtime runtime = Runtime.getRuntime();
        return runtime.totalMemory() - runtime.freeMemory();
    }

    private void stubInitializeUpload(long fileSize, int parts) {
        StringBuilder instructions = new StringBuilder("[");
        for (int i = 0; i < parts; i++) {
            long first = i * PART;
            long last = Math.min(fileSize - 1, first + PART - 1);
            if (i > 0) {
                instructions.append(',');
            }
            instructions.append("""
                    {"uploadUrl":"https://api.linkedin.com/upload/video-part/%d","firstByte":%d,"lastByte":%d}
                    """.formatted(i, first, last).trim());
        }
        instructions.append(']');
        wiremock.register(post(urlPathEqualTo("/rest/videos"))
                .withQueryParam("action", equalTo("initializeUpload"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"value":{"video":"%s","uploadToken":"tok-1","uploadInstructions":%s}}
                                """.formatted(VIDEO_URN, instructions))));
    }

    private void stubPartUploads(int parts) {
        for (int i = 0; i < parts; i++) {
            int index = i;
            wiremock.register(put(urlPathEqualTo("/upload/video-part/" + i))
                    .willReturn(aResponse().withStatus(200).withHeader("ETag", "\"etag-" + index + "\"")));
        }
    }

    private void stubFinalize() {
        wiremock.register(post(urlPathEqualTo("/rest/videos"))
                .withQueryParam("action", equalTo("finalizeUpload"))
                .willReturn(aResponse().withStatus(200)));
    }

    private void stubVideoProcessingAvailable() {
        wiremock.register(com.github.tomakehurst.wiremock.client.WireMock.get(urlPathMatching("/rest/videos/.*"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("{\"status\":\"AVAILABLE\"}")));
    }

    private void stubCreatePost() {
        wiremock.register(post(urlPathEqualTo("/rest/posts"))
                .willReturn(aResponse().withStatus(201).withHeader("x-restli-id", POST_URN)));
    }

    private UUID uploadSizedVideo(long size) throws IOException {
        byte[] header = MediaFixtures.mp4Header(640, 360, 1000, (int) Math.min(size, 4096));
        byte[] payload = new byte[(int) size];
        System.arraycopy(header, 0, payload, 0, Math.min(header.length, payload.length));
        return mediaService.upload(Owners.admin(), new ByteArrayInputStream(payload), "clip.mp4").asset().id();
    }

    private String sessionJson(long fileSize, UUID assetId, int parts) {
        StringBuilder instructions = new StringBuilder("[");
        for (int i = 0; i < parts; i++) {
            long first = i * PART;
            long last = Math.min(fileSize - 1, first + PART - 1);
            if (i > 0) {
                instructions.append(',');
            }
            instructions.append("""
                    {"uploadUrl":"https://api.linkedin.com/upload/video-part/%d","firstByte":%d,"lastByte":%d}
                    """.formatted(i, first, last).trim());
        }
        instructions.append(']');
        return """
                {"videoUrn":"%s","uploadToken":"tok-1","instructions":%s,"mediaAssetId":"%s","uploadRestartCount":0}
                """.formatted(VIDEO_URN, instructions, assetId).replaceAll("\\s+", " ").trim();
    }

    private UUID insertVideoPost(UUID videoId, String text) {
        UUID pubId = UUID.randomUUID();
        PublicationItem item = new PublicationItem(UUID.randomUUID(), 0, "Title", text,
                List.of(new PublicationItemMedia(videoId, 0, MediaRole.PRIMARY)));
        Publication draft = Publication.draft(pubId, Owners.admin(), null, accountId, PublicationFormat.LINKEDIN_VIDEO, false,
                List.of(item), T0);
        draft = draft.scheduledFor(T0, T0);
        draft = draft.transitionTo(PublicationStatus.SCHEDULED, T0).transitionTo(PublicationStatus.APPROVED, T0);
        publications.save(draft);
        return pubId;
    }

    private void beginPublishing(UUID pubId, List<PublicationStep> planned) {
        Publication pub = publications.findByIdAcrossOwners(pubId).orElseThrow();
        if (pub.status() == PublicationStatus.APPROVED) {
            publications.save(pub.transitionTo(PublicationStatus.PUBLISHING, T0));
        }
        for (PublicationStep step : planned) {
            steps.save(step);
        }
    }

    private UUID seedAccount() {
        UUID id = UUID.randomUUID();
        accounts.save(
                new SocialAccount(id, Owners.admin(), Network.LINKEDIN, PERSON_URN, "Video", "Video", AccountStatus.ACTIVE, T0,
                        T0));
        vault.store(id, CredentialKind.ACCESS_TOKEN, Secret.of(ACCESS), T0.plus(Duration.ofDays(55)));
        return id;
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

    public static final class LinkedInVideoProfile implements QuarkusTestProfile {

        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of(
                    "quarkus.arc.exclude-types",
                    "dev.omatheusmesmo.ahem.support.FakeLinkedInPublisher,dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramOAuthProvider,dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramAccountHealthEnricher",
                    "ahem.networks.linkedin.enabled", "true",
                    "ahem.networks.linkedin.client-id", "fake-li-client",
                    "ahem.networks.linkedin.client-secret", "fake-li-secret",
                    "ahem.scheduler.max-waits", "5");
        }
    }
}
