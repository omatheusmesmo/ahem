package dev.omatheusmesmo.ahem.adapter.out.network.instagram;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.containing;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder;
import com.github.tomakehurst.wiremock.stubbing.Scenario;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;

import dev.omatheusmesmo.ahem.application.tenancy.AcrossOwners;
import dev.omatheusmesmo.ahem.domain.CredentialKind;
import dev.omatheusmesmo.ahem.domain.Publication;
import dev.omatheusmesmo.ahem.domain.PublicationStatus;
import dev.omatheusmesmo.ahem.domain.Secret;
import dev.omatheusmesmo.ahem.support.OAuthTestResource;
import dev.omatheusmesmo.ahem.support.Owners;
import io.quarkiverse.wiremock.devservice.ConnectWireMock;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;

@AcrossOwners
@QuarkusTest
@QuarkusTestResource(OAuthTestResource.class)
@ConnectWireMock(restClient = "instagram-graph")
@TestProfile(InstagramCarouselPublisherTest.InstagramPublisherProfile.class)
class InstagramReelPublisherTest extends InstagramCarouselPublisherTestSupport {

    @Test
    void publishesReelWithSignedVideoAndVerticalJpegCoverAfterThreePolls() {
        UUID videoId = uploadReelVideo();
        UUID coverId = uploadReelCover();
        UUID publicationId = createReelPublication("Three poll Reel", true, videoId, coverId);
        stubReelCreate("reel-container", true);
        stubReelStatusSequence("reel-container", List.of("IN_PROGRESS", "IN_PROGRESS", "FINISHED"));
        stubRecentMediaEmpty();
        stubPublish("reel-container", "reel-media");
        stubPermalink("reel-media", "https://www.instagram.com/reel/reel-media/");

        assertEquals(1, dispatcher.dispatchDue("instagram-reel-test"));
        Publication processing = publications.findByIdAcrossOwners(publicationId).orElseThrow();
        assertEquals(PublicationStatus.PUBLISHING, processing.status(), processing.failureReason());

        LoggedRequest create = reelCreateRequests().getFirst();
        assertTrue(create.getBodyAsString().contains("media_type=REELS"));
        assertTrue(create.getBodyAsString().contains("share_to_feed=false"));
        assertTrue(create.getBodyAsString().contains("is_ai_generated=true"));
        assertFalse(create.getBodyAsString().contains("upload_type"));
        assertFalse(create.getBodyAsString().contains("thumb_offset"));

        String videoUrl = formValue(create, "video_url");
        String coverUrl = formValue(create, "cover_url");
        assertTrue(videoUrl.startsWith("http://localhost:8080/public/media/"));
        assertTrue(coverUrl.startsWith("http://localhost:8080/public/media/"));
        assertEquals("video/mp4", given().when().get(URI.create(videoUrl).getPath())
                .then().statusCode(200).extract().contentType());
        byte[] cover = given().when().get(URI.create(coverUrl).getPath())
                .then().statusCode(200).contentType("image/jpeg").extract().asByteArray();
        assertEquals(0xFF, cover[0] & 0xFF);
        assertEquals(0xD8, cover[1] & 0xFF);

        for (int poll = 0; poll < 3; poll++) {
            clock.advance(Duration.ofSeconds(1));
            assertEquals(1, dispatcher.dispatchDue("instagram-reel-test"));
        }

        Publication published = publications.findByIdAcrossOwners(publicationId).orElseThrow();
        assertEquals(PublicationStatus.PUBLISHED, published.status(), published.failureReason());
        assertEquals("reel-media", published.externalId());
        assertEquals("https://www.instagram.com/reel/reel-media/", published.permalink());
        wiremock.verify(3, getRequestedFor(urlPathEqualTo(VERSION + "/reel-container"))
                .withQueryParam("fields", equalTo("status_code,status")));
        wiremock.verify(1, postRequestedFor(urlPathEqualTo(PUBLISH_PATH))
                .withRequestBody(containing("creation_id=reel-container")));
    }

    @Test
    void usesConfiguredThumbOffsetWhenThereIsNoCoverAndOmitsAiFlag() {
        UUID videoId = uploadReelVideo();
        UUID publicationId = createReelPublication("No cover Reel", false, videoId, null);
        stubReelCreate("no-cover-container", false);
        stubReelStatusSequence("no-cover-container", List.of("FINISHED"));
        stubRecentMediaEmpty();
        stubPublish("no-cover-container", "no-cover-media");
        stubPermalink("no-cover-media", "https://www.instagram.com/reel/no-cover-media/");

        assertEquals(1, dispatcher.dispatchDue("instagram-reel-test"));
        clock.advance(Duration.ofSeconds(1));
        assertEquals(1, dispatcher.dispatchDue("instagram-reel-test"));

        LoggedRequest create = reelCreateRequests().getFirst();
        assertTrue(create.getBodyAsString().contains("thumb_offset=1500"));
        assertTrue(create.getBodyAsString().contains("share_to_feed=false"));
        assertFalse(create.getBodyAsString().contains("cover_url"));
        assertFalse(create.getBodyAsString().contains("is_ai_generated"));
        assertEquals(PublicationStatus.PUBLISHED, publications.findByIdAcrossOwners(publicationId).orElseThrow().status());
    }

    @Test
    void retriesTransientPublishErrorWithPersistedContainerInsteadOfCreatingAnother() {
        UUID videoId = uploadReelVideo();
        UUID publicationId = createReelPublication("Transient publish error", false, videoId, null);
        stubReelCreate("retry-container", false);
        stubReelStatusSequence("retry-container", List.of("FINISHED"));
        String recentScenario = "recent-after-ambiguous-publish-" + publicationId;
        wiremock.register(get(urlPathEqualTo(VERSION + "/" + IG_USER_ID + "/media"))
                .withQueryParam("fields", equalTo("id,caption,timestamp"))
                .inScenario(recentScenario)
                .whenScenarioStateIs(Scenario.STARTED)
                .willSetStateTo("published")
                .willReturn(json("{\"data\":[]}")));
        wiremock.register(get(urlPathEqualTo(VERSION + "/" + IG_USER_ID + "/media"))
                .withQueryParam("fields", equalTo("id,caption,timestamp"))
                .inScenario(recentScenario)
                .whenScenarioStateIs("published")
                .willReturn(json("{\"data\":[{\"id\":\"retry-media\","
                        + "\"caption\":\"Transient publish error\","
                        + "\"timestamp\":\"" + T0.plusSeconds(1) + "\"}]}")));
        String scenario = "transient-publish-" + publicationId;
        wiremock.register(post(urlPathEqualTo(PUBLISH_PATH))
                .withRequestBody(containing("creation_id=retry-container"))
                .inScenario(scenario)
                .whenScenarioStateIs(Scenario.STARTED)
                .willSetStateTo("retry")
                .willReturn(aResponse().withStatus(400).withHeader("Content-Type", "application/json")
                        .withHeader("Retry-After", "8")
                        .withBody("{\"error\":{\"code\":1,\"message\":\"An unknown error occurred\"}}")));
        wiremock.register(post(urlPathEqualTo(PUBLISH_PATH))
                .withRequestBody(containing("creation_id=retry-container"))
                .inScenario(scenario)
                .whenScenarioStateIs("retry")
                .willReturn(json("{\"id\":\"retry-media\"}")));
        stubPermalink("retry-media", "https://www.instagram.com/reel/retry-media/");

        assertEquals(1, dispatcher.dispatchDue("instagram-reel-test"));
        clock.advance(Duration.ofSeconds(1));
        assertEquals(1, dispatcher.dispatchDue("instagram-reel-test"));
        assertEquals(PublicationStatus.PUBLISHING, publications.findByIdAcrossOwners(publicationId).orElseThrow().status());
        clock.advance(Duration.ofSeconds(8));
        assertEquals(1, dispatcher.dispatchDue("instagram-reel-test"));

        Publication published = publications.findByIdAcrossOwners(publicationId).orElseThrow();
        assertEquals(PublicationStatus.PUBLISHED, published.status(), published.failureReason());
        assertEquals("retry-media", published.externalId());
        assertEquals(1, reelCreateRequests().size());
        assertEquals(1, wiremock.findAll(postRequestedFor(urlPathEqualTo(PUBLISH_PATH))).size());
        assertTrue(wiremock.findAll(postRequestedFor(urlPathEqualTo(PUBLISH_PATH)))
                .stream().allMatch(request -> request.getBodyAsString().contains("creation_id=retry-container")));
    }

    @Test
    void signedReelVideoUrlSupportsHeadAndRangesAfterTheDefaultTtl() {
        UUID videoId = uploadReelVideo();
        createReelPublication("Gateway range requests", false, videoId, null);
        stubReelCreate("range-container", false);

        assertEquals(1, dispatcher.dispatchDue("instagram-reel-test"));
        String videoUrl = formValue(reelCreateRequests().getFirst(), "video_url");
        String path = URI.create(videoUrl).getPath();
        clock.advance(Duration.ofHours(24));

        given().head(path)
                .then().statusCode(200).contentType("video/mp4").header("Accept-Ranges", "bytes");
        var partial = given().header("Range", "bytes=0-7").when().get(path)
                .then().statusCode(206).contentType("video/mp4");
        assertTrue(partial.extract().header("Content-Range").startsWith("bytes 0-7/"));
        assertEquals(8, partial.extract().asByteArray().length);
    }

    @Test
    void unsupportedAiLabelFallsBackOnceAndCreatesOneLinkedManualTask() {
        UUID videoId = uploadReelVideo();
        UUID publicationId = createReelPublication("AI label fallback", true, videoId, null);
        stubAiLabelRejectionThenCreate("fallback-container");
        stubReelStatusSequence("fallback-container", List.of("FINISHED"));
        stubRecentMediaEmpty();
        stubPublish("fallback-container", "fallback-media");
        stubPermalink("fallback-media", "https://www.instagram.com/reel/fallback-media/");

        assertEquals(1, dispatcher.dispatchDue("instagram-reel-test"));
        clock.advance(Duration.ofSeconds(1));
        assertEquals(1, dispatcher.dispatchDue("instagram-reel-test"));

        assertEquals(PublicationStatus.PUBLISHED, publications.findByIdAcrossOwners(publicationId).orElseThrow().status());
        assertEquals(2, reelCreateRequests().size());
        assertTrue(reelCreateRequests().getFirst().getBodyAsString().contains("is_ai_generated=true"));
        assertFalse(reelCreateRequests().getLast().getBodyAsString().contains("is_ai_generated"));
        assertEquals(1L, manualTaskCount(publicationId));
        String link = (String) QuarkusTransaction.requiringNew().call(() -> entityManager.createNativeQuery(
                "select link from manual_task where publication_id = :publicationId and kind = :kind")
                .setParameter("publicationId", publicationId)
                .setParameter("kind", "INSTAGRAM_AI_LABEL")
                .getSingleResult());
        assertEquals("https://www.instagram.com/reel/fallback-media/", link);

        manualTasks.open(Owners.admin(), publicationId, "INSTAGRAM_AI_LABEL", "Turn on the AI label on this Reel",
                "Open this Reel on Instagram and turn on the AI-generated content label.", link);
        assertEquals(1L, manualTaskCount(publicationId));
    }

    @Test
    void permissionErrorForAiLabelDoesNotTriggerUnflaggedRetry() {
        UUID videoId = uploadReelVideo();
        UUID publicationId = createReelPublication("AI permission error", true, videoId, null);
        wiremock.register(post(urlPathEqualTo(MEDIA_PATH))
                .withRequestBody(containing("media_type=REELS"))
                .withRequestBody(containing("is_ai_generated=true"))
                .willReturn(aResponse().withStatus(400).withHeader("Content-Type", "application/json")
                        .withBody("{\"error\":{\"code\":10,\"message\":\"Permission denied\"}}")));

        assertEquals(1, dispatcher.dispatchDue("instagram-reel-test"));

        assertEquals(PublicationStatus.NEEDS_ATTENTION,
                publications.findByIdAcrossOwners(publicationId).orElseThrow().status());
        assertEquals(1, reelCreateRequests().size());
        assertEquals(0L, manualTaskCountByKind(publicationId, "INSTAGRAM_AI_LABEL"));
        assertEquals(1L, manualTaskCountByKind(publicationId, "NEEDS_ATTENTION"));
    }

    @Test
    void processingErrorSurfacesMetaStatusDetail() {
        UUID videoId = uploadReelVideo();
        UUID publicationId = createReelPublication("Processing error Reel", false, videoId, null);
        stubReelCreate("error-container", false);
        wiremock.register(get(urlPathEqualTo(VERSION + "/error-container"))
                .withQueryParam("fields", equalTo("status_code,status"))
                .willReturn(json("{\"status_code\":\"ERROR\",\"status\":\"2207009\"}")));

        assertEquals(1, dispatcher.dispatchDue("instagram-reel-test"));
        clock.advance(Duration.ofSeconds(1));
        assertEquals(1, dispatcher.dispatchDue("instagram-reel-test"));

        Publication failed = publications.findByIdAcrossOwners(publicationId).orElseThrow();
        assertEquals(PublicationStatus.FAILED, failed.status());
        assertTrue(failed.failureReason().contains("2207009"));
        assertTrue(wiremock.findAll(postRequestedFor(urlPathEqualTo(PUBLISH_PATH))).isEmpty());
    }

    @Test
    void processingErrorWithoutADownloadHintsThatThePublicMediaPathIsBlocked() {
        UUID publicationId = createLaterReelPublication("Never fetched Reel");

        Publication failed = failReelContainer(publicationId, "unfetched-container", false);

        String videoPath = URI.create(formValue(reelCreateRequests().getFirst(), "video_url")).getPath();
        String token = videoPath.split("/")[3];
        assertTrue(failed.failureReason().endsWith("failed: 2207076. Instagram never requested the file from Ahem. "
                + "Check that http://localhost:8080/public/media/ is reachable from the internet with no country "
                + "block, bot challenge or login in front of it."), failed.failureReason());
        assertFalse(failed.failureReason().contains(token), failed.failureReason());
    }

    @Test
    void processingErrorAfterADownloadKeepsOnlyInstagramsReason() {
        UUID publicationId = createLaterReelPublication("Fetched Reel");

        Publication failed = failReelContainer(publicationId, "fetched-container", true);

        assertEquals("Instagram Reel container processing failed: 2207076", failed.failureReason());
    }

    private UUID createLaterReelPublication(String caption) {
        clock.fix(Instant.now().plus(Duration.ofMinutes(1)).truncatedTo(ChronoUnit.SECONDS));
        vault.store(accountId, CredentialKind.ACCESS_TOKEN, Secret.of(ACCESS),
                clock.instant().plus(Duration.ofDays(30)));
        return createReelPublication(caption, false, uploadReelVideo(), null, clock.instant());
    }

    private Publication failReelContainer(UUID publicationId, String containerId, boolean download) {
        stubReelCreate(containerId, false);
        wiremock.register(get(urlPathEqualTo(VERSION + "/" + containerId))
                .withQueryParam("fields", equalTo("status_code,status"))
                .willReturn(json("{\"status_code\":\"ERROR\",\"status\":\"2207076\"}")));

        assertEquals(1, dispatcher.dispatchDue("instagram-reel-test"));
        if (download) {
            given().when().get(URI.create(formValue(reelCreateRequests().getFirst(), "video_url")).getPath())
                    .then().statusCode(200);
        }
        clock.advance(Duration.ofSeconds(1));
        assertEquals(1, dispatcher.dispatchDue("instagram-reel-test"));

        Publication failed = publications.findByIdAcrossOwners(publicationId).orElseThrow();
        assertEquals(PublicationStatus.FAILED, failed.status());
        return failed;
    }

    @Test
    void retryAfterAProcessingErrorCreatesANewContainerAndLeavesTheFailedOneAlone() {
        UUID videoId = uploadReelVideo();
        UUID publicationId = createReelPublication("Retried Reel", false, videoId, null);
        String scenario = "failed-container-" + publicationId;
        wiremock.register(post(urlPathEqualTo(MEDIA_PATH))
                .withRequestBody(containing("media_type=REELS"))
                .inScenario(scenario)
                .whenScenarioStateIs(Scenario.STARTED)
                .willSetStateTo("failed")
                .willReturn(json("{\"id\":\"dead-container\"}")));
        wiremock.register(post(urlPathEqualTo(MEDIA_PATH))
                .withRequestBody(containing("media_type=REELS"))
                .inScenario(scenario)
                .whenScenarioStateIs("failed")
                .willReturn(json("{\"id\":\"second-container\"}")));
        wiremock.register(get(urlPathEqualTo(VERSION + "/dead-container"))
                .withQueryParam("fields", equalTo("status_code,status"))
                .willReturn(json("{\"status_code\":\"ERROR\",\"status\":"
                        + "\"Media upload has failed with error code 2207076\"}")));
        stubReelStatusSequence("second-container", List.of("FINISHED"));
        stubRecentMediaEmpty();
        stubPublish("second-container", "second-media");
        stubPermalink("second-media", "https://www.instagram.com/reel/second-media/");

        assertEquals(1, dispatcher.dispatchDue("instagram-reel-test"));
        clock.advance(Duration.ofSeconds(1));
        assertEquals(1, dispatcher.dispatchDue("instagram-reel-test"));
        assertEquals(PublicationStatus.FAILED,
                publications.findByIdAcrossOwners(publicationId).orElseThrow().status());
        clock.advance(Duration.ofHours(1));
        assertEquals(0, dispatcher.dispatchDue("instagram-reel-test"));
        assertEquals(1, reelCreateRequests().size());

        publicationService.retry(Owners.admin(), publicationId);
        assertEquals(1, dispatcher.dispatchDue("instagram-reel-test"));
        clock.advance(Duration.ofSeconds(1));
        assertEquals(1, dispatcher.dispatchDue("instagram-reel-test"));

        Publication published = publications.findByIdAcrossOwners(publicationId).orElseThrow();
        assertEquals(PublicationStatus.PUBLISHED, published.status(), published.failureReason());
        assertEquals("second-media", published.externalId());
        assertEquals(2, reelCreateRequests().size());
        wiremock.verify(1, getRequestedFor(urlPathEqualTo(VERSION + "/dead-container")));
    }

    @Test
    void retryDoesNotSendAgainAReelRefusedAsSpam() {
        UUID videoId = uploadReelVideo();
        UUID publicationId = createReelPublication("Refused Reel", false, videoId, null);
        stubReelCreate("refused-container", false);
        wiremock.register(get(urlPathEqualTo(VERSION + "/refused-container"))
                .withQueryParam("fields", equalTo("status_code,status"))
                .willReturn(json("{\"status_code\":\"ERROR\",\"status\":"
                        + "\"Media upload has failed with error code 2207051\"}")));

        assertEquals(1, dispatcher.dispatchDue("instagram-reel-test"));
        clock.advance(Duration.ofSeconds(1));
        assertEquals(1, dispatcher.dispatchDue("instagram-reel-test"));
        publicationService.retry(Owners.admin(), publicationId);
        assertEquals(1, dispatcher.dispatchDue("instagram-reel-test"));

        Publication refused = publications.findByIdAcrossOwners(publicationId).orElseThrow();
        assertEquals(PublicationStatus.FAILED, refused.status());
        assertTrue(refused.failureReason().contains("suspected spam"), refused.failureReason());
        assertEquals(1, reelCreateRequests().size());
        wiremock.verify(1, getRequestedFor(urlPathEqualTo(VERSION + "/refused-container")));
    }

    @Test
    void stopsPollingAtFiveMinutesAfterFiveInProgressResponses() {
        UUID videoId = uploadReelVideo();
        UUID publicationId = createReelPublication("Slow Reel", false, videoId, null);
        stubReelCreate("slow-container", false);
        wiremock.register(get(urlPathEqualTo(VERSION + "/slow-container"))
                .withQueryParam("fields", equalTo("status_code,status"))
                .willReturn(json("{\"status_code\":\"IN_PROGRESS\",\"status\":\"PROCESSING\"}")));

        assertEquals(1, dispatcher.dispatchDue("instagram-reel-test"));
        for (int minute = 0; minute < 5; minute++) {
            clock.advance(Duration.ofMinutes(1));
            assertEquals(1, dispatcher.dispatchDue("instagram-reel-test"));
        }

        Publication needsAttention = publications.findByIdAcrossOwners(publicationId).orElseThrow();
        assertEquals(PublicationStatus.NEEDS_ATTENTION, needsAttention.status());
        assertTrue(needsAttention.failureReason().contains("five-minute"));
        assertEquals(5, wiremock.findAll(getRequestedFor(urlPathEqualTo(VERSION + "/slow-container"))).size());
        assertTrue(wiremock.findAll(postRequestedFor(urlPathEqualTo(PUBLISH_PATH))).isEmpty());
    }

    @Test
    void recognizesAnAlreadyPublishedContainerWithoutPublishingTwice() {
        UUID videoId = uploadReelVideo();
        UUID publicationId = createReelPublication("Already published Reel", false, videoId, null);
        stubReelCreate("published-container", false);
        stubReelStatusSequence("published-container", List.of("PUBLISHED"));
        wiremock.register(get(urlPathEqualTo(VERSION + "/" + IG_USER_ID + "/media"))
                .willReturn(json("{\"data\":[{\"id\":\"existing-reel\","
                        + "\"caption\":\"Already published Reel\","
                        + "\"timestamp\":\"" + T0.plusSeconds(1) + "\"}]}")));
        stubPermalink("existing-reel", "https://www.instagram.com/reel/existing-reel/");

        assertEquals(1, dispatcher.dispatchDue("instagram-reel-test"));
        clock.advance(Duration.ofSeconds(1));
        assertEquals(1, dispatcher.dispatchDue("instagram-reel-test"));

        Publication published = publications.findByIdAcrossOwners(publicationId).orElseThrow();
        assertEquals(PublicationStatus.PUBLISHED, published.status(), published.failureReason());
        assertEquals("existing-reel", published.externalId());
        assertTrue(wiremock.findAll(postRequestedFor(urlPathEqualTo(PUBLISH_PATH))).isEmpty());
    }

    @Test
    void adoptsARecentReelWithoutCaptionInsteadOfPublishingAgain() {
        UUID videoId = uploadReelVideo();
        UUID publicationId = createReelPublication("", false, videoId, null);
        stubReelCreate("silent-container", false);
        stubReelStatusSequence("silent-container", List.of("FINISHED"));
        wiremock.register(get(urlPathEqualTo(VERSION + "/" + IG_USER_ID + "/media"))
                .willReturn(json("{\"data\":[{\"id\":\"silent-reel\",\"timestamp\":\""
                        + InstagramMediaPages.timestamp(T0) + "\"}]}")));
        stubPermalink("silent-reel", "https://www.instagram.com/reel/silent-reel/");

        assertEquals(1, dispatcher.dispatchDue("instagram-reel-test"));
        clock.advance(Duration.ofSeconds(1));
        assertEquals(1, dispatcher.dispatchDue("instagram-reel-test"));

        Publication published = publications.findByIdAcrossOwners(publicationId).orElseThrow();
        assertEquals(PublicationStatus.PUBLISHED, published.status(), published.failureReason());
        assertEquals("silent-reel", published.externalId());
        assertTrue(wiremock.findAll(postRequestedFor(urlPathEqualTo(PUBLISH_PATH))).isEmpty());
    }

    @Test
    void rebuildsAnExpiredContainerOnlyAfterRecheckingQuota() {
        UUID videoId = uploadReelVideo();
        UUID publicationId = createReelPublication("Expired Reel container", false, videoId, null);
        String scenario = "expired-container-" + publicationId;
        wiremock.register(post(urlPathEqualTo(MEDIA_PATH))
                .withRequestBody(containing("media_type=REELS"))
                .inScenario(scenario)
                .whenScenarioStateIs(Scenario.STARTED)
                .willSetStateTo("expired")
                .willReturn(json("{\"id\":\"expired-container\"}")));
        wiremock.register(post(urlPathEqualTo(MEDIA_PATH))
                .withRequestBody(containing("media_type=REELS"))
                .inScenario(scenario)
                .whenScenarioStateIs("expired")
                .willReturn(json("{\"id\":\"replacement-container\"}")));
        stubReelStatusSequence("expired-container", List.of("EXPIRED"));
        stubReelStatusSequence("replacement-container", List.of("FINISHED"));
        stubRecentMediaEmpty();
        stubPublish("replacement-container", "replacement-media");
        stubPermalink("replacement-media", "https://www.instagram.com/reel/replacement-media/");

        assertEquals(1, dispatcher.dispatchDue("instagram-reel-test"));
        clock.advance(Duration.ofSeconds(1));
        assertEquals(1, dispatcher.dispatchDue("instagram-reel-test"));
        clock.advance(Duration.ofSeconds(1));
        assertEquals(1, dispatcher.dispatchDue("instagram-reel-test"));

        assertEquals(PublicationStatus.PUBLISHED, publications.findByIdAcrossOwners(publicationId).orElseThrow().status());
        assertEquals(2, reelCreateRequests().size());
        wiremock.verify(2, getRequestedFor(urlPathEqualTo(VERSION + "/" + IG_USER_ID + "/content_publishing_limit")));
        wiremock.verify(1, postRequestedFor(urlPathEqualTo(PUBLISH_PATH))
                .withRequestBody(containing("creation_id=replacement-container")));
    }

    private void stubReelCreate(String containerId, boolean aiGenerated) {
        var request = post(urlPathEqualTo(MEDIA_PATH)).withRequestBody(containing("media_type=REELS"));
        if (aiGenerated) {
            request = request.withRequestBody(containing("is_ai_generated=true"));
        } else {
            request = request.withRequestBody(containing("video_url="));
        }
        wiremock.register(request.willReturn(json("{\"id\":\"" + containerId + "\"}")));
    }

    private void stubAiLabelRejectionThenCreate(String containerId) {
        String scenario = "ai-label-fallback-" + containerId;
        wiremock.register(post(urlPathEqualTo(MEDIA_PATH))
                .withRequestBody(containing("is_ai_generated=true"))
                .inScenario(scenario)
                .whenScenarioStateIs(Scenario.STARTED)
                .willSetStateTo("rejected")
                .willReturn(aResponse().withStatus(400).withHeader("Content-Type", "application/json")
                        .withBody("{\"error\":{\"code\":100,"
                                + "\"message\":\"Unsupported parameter is_ai_generated\"}}")));
        wiremock.register(post(urlPathEqualTo(MEDIA_PATH))
                .withRequestBody(containing("media_type=REELS"))
                .inScenario(scenario)
                .whenScenarioStateIs("rejected")
                .willReturn(json("{\"id\":\"" + containerId + "\"}")));
    }

    private void stubReelStatusSequence(String containerId, List<String> statuses) {
        String scenario = "reel-status-" + containerId;
        String state = Scenario.STARTED;
        for (int index = 0; index < statuses.size(); index++) {
            String nextState = "poll-" + (index + 1);
            var request = get(urlPathEqualTo(VERSION + "/" + containerId))
                    .withQueryParam("fields", equalTo("status_code,status"))
                    .inScenario(scenario)
                    .whenScenarioStateIs(state);
            if (index < statuses.size() - 1) {
                request = request.willSetStateTo(nextState);
            }
            wiremock.register(request.willReturn(json("{\"status_code\":\"" + statuses.get(index)
                    + "\",\"status\":\"PROCESSING\"}")));
            state = nextState;
        }
    }

    private List<LoggedRequest> reelCreateRequests() {
        return wiremock.findAll(postRequestedFor(urlPathEqualTo(MEDIA_PATH))
                .withRequestBody(containing("media_type=REELS")));
    }

    private long manualTaskCountByKind(UUID publicationId, String kind) {
        return QuarkusTransaction.requiringNew().call(() -> ((Number) entityManager.createNativeQuery(
                "select count(*) from manual_task where publication_id = :publicationId and kind = :kind")
                .setParameter("publicationId", publicationId)
                .setParameter("kind", kind)
                .getSingleResult()).longValue());
    }

    private static ResponseDefinitionBuilder json(String body) {
        return aResponse().withStatus(200).withHeader("Content-Type", "application/json").withBody(body);
    }
}
