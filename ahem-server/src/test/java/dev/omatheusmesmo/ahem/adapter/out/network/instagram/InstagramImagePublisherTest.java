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
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import jakarta.inject.Inject;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder;
import com.github.tomakehurst.wiremock.stubbing.Scenario;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;

import dev.omatheusmesmo.ahem.application.content.PublicationValidator;
import dev.omatheusmesmo.ahem.application.port.MediaAssetRepository;
import dev.omatheusmesmo.ahem.application.publishing.StepContext;
import dev.omatheusmesmo.ahem.application.publishing.StepResult;
import dev.omatheusmesmo.ahem.application.tenancy.AcrossOwners;
import dev.omatheusmesmo.ahem.domain.DomainException;
import dev.omatheusmesmo.ahem.domain.MediaAsset;
import dev.omatheusmesmo.ahem.domain.MediaRole;
import dev.omatheusmesmo.ahem.domain.Publication;
import dev.omatheusmesmo.ahem.domain.PublicationFormat;
import dev.omatheusmesmo.ahem.domain.PublicationItem;
import dev.omatheusmesmo.ahem.domain.PublicationItemMedia;
import dev.omatheusmesmo.ahem.domain.PublicationStatus;
import dev.omatheusmesmo.ahem.domain.PublicationStep;
import dev.omatheusmesmo.ahem.support.OAuthTestResource;
import dev.omatheusmesmo.ahem.support.Owners;
import io.quarkiverse.wiremock.devservice.ConnectWireMock;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;

@AcrossOwners
@QuarkusTest
@QuarkusTestResource(OAuthTestResource.class)
@ConnectWireMock(restClient = "instagram-graph")
@TestProfile(InstagramCarouselPublisherTest.InstagramPublisherProfile.class)
class InstagramImagePublisherTest extends InstagramCarouselPublisherTestSupport {

    @Inject
    InstagramImagePublisher imagePublisher;

    @Inject
    PublicationValidator validator;

    @Inject
    MediaAssetRepository mediaAssets;

    private final List<UUID> syntheticAssets = new ArrayList<>();

    @AfterEach
    void removeSyntheticAssets() {
        syntheticAssets.forEach(id -> mediaAssets.deleteById(Owners.admin(), id));
        syntheticAssets.clear();
    }

    @Test
    void publishesPngAsSignedJpegWithCaptionAndAltText() {
        UUID asset = uploadImage(7);
        String caption = "Single image post " + UUID.randomUUID();
        UUID publicationId = createImagePublication(caption, false, asset, "A red square");
        stubSingleImageCreate(asset, publicationId, caption, false, "image-container");
        stubImageStatus("image-container", "IN_PROGRESS", "FINISHED");
        stubRecentMediaEmpty();
        stubPublish("image-container", "image-media");
        stubPermalink("image-media", "https://www.instagram.com/p/image-media/");

        assertEquals(1, dispatcher.dispatchDue("instagram-image-test"));
        assertEquals(PublicationStatus.PUBLISHING, publications.findByIdAcrossOwners(publicationId).orElseThrow().status());

        LoggedRequest create = createRequests().getFirst();
        assertEquals("A red square", formValue(create, "alt_text"));
        assertFalse(create.getBodyAsString().contains("media_type"));
        assertFalse(create.getBodyAsString().contains("is_carousel_item"));
        assertFalse(create.getBodyAsString().contains("is_ai_generated"));
        String imageUrl = formValue(create, "image_url");
        byte[] jpeg = given().when().get(URI.create(imageUrl).getPath())
                .then().statusCode(200).contentType("image/jpeg").extract().asByteArray();
        assertEquals(0xFF, jpeg[0] & 0xFF);
        assertEquals(0xD8, jpeg[1] & 0xFF);

        clock.advance(Duration.ofSeconds(5));
        assertEquals(1, dispatcher.dispatchDue("instagram-image-test"));

        Publication published = publications.findByIdAcrossOwners(publicationId).orElseThrow();
        assertEquals(PublicationStatus.PUBLISHED, published.status(), published.failureReason());
        assertEquals("image-media", published.externalId());
        assertEquals("https://www.instagram.com/p/image-media/", published.permalink());
        assertEquals("A red square", published.items().getFirst().altText());
        assertEquals(1, createRequests().size());
        wiremock.verify(1, postRequestedFor(urlPathEqualTo(PUBLISH_PATH))
                .withRequestBody(containing("creation_id=image-container")));
    }

    @Test
    void anAccountOfUnifiedLoginPublishesOnGraphFacebookCom() {
        UUID publicationId = createImagePublication("Unified post", false, uploadImage(14), null);
        UUID accountId = publications.findByIdAcrossOwners(publicationId).orElseThrow().accountId();
        accounts.save(accounts.findByIdAcrossOwners(accountId).orElseThrow()
                .withGrantedScopes("instagram_basic", T0));
        String unified = "/unified";
        wiremock.register(get(urlPathEqualTo(unified + QUOTA_PATH))
                .willReturn(response(200, "{\"data\":[{\"quota_usage\":0,\"config\":{\"quota_total\":100}}]}")));
        wiremock.register(post(urlPathEqualTo(unified + MEDIA_PATH))
                .willReturn(response(200, "{\"id\":\"unified-container\"}")));
        wiremock.register(get(urlPathEqualTo(unified + VERSION + "/unified-container"))
                .willReturn(response(200, "{\"status_code\":\"FINISHED\"}")));
        wiremock.register(get(urlPathEqualTo(unified + MEDIA_PATH))
                .willReturn(response(200, "{\"data\":[]}")));
        wiremock.register(post(urlPathEqualTo(unified + PUBLISH_PATH))
                .willReturn(response(200, "{\"id\":\"unified-media\"}")));
        wiremock.register(get(urlPathEqualTo(unified + VERSION + "/unified-media"))
                .willReturn(response(200, "{\"permalink\":\"https://www.instagram.com/p/unified-media/\"}")));

        assertEquals(1, dispatcher.dispatchDue("instagram-image-test"));

        Publication published = publications.findByIdAcrossOwners(publicationId).orElseThrow();
        assertEquals(PublicationStatus.PUBLISHED, published.status(), published.failureReason());
        assertEquals("unified-media", published.externalId());
        assertTrue(createRequests().isEmpty());
    }

    @Test
    void containerErrorFailsWithInstagramStatusAndAdvice() {
        UUID publicationId = createImagePublication("Broken image", false, uploadImage(8), null);
        wiremock.register(post(urlPathEqualTo(MEDIA_PATH))
                .willReturn(response(200, "{\"id\":\"error-container\"}")));
        wiremock.register(get(urlPathEqualTo(VERSION + "/error-container"))
                .withQueryParam("fields", equalTo("status_code,status"))
                .willReturn(response(200,
                        "{\"status_code\":\"ERROR\",\"status\":\"Error: Media download has failed\"}")));

        assertEquals(1, dispatcher.dispatchDue("instagram-image-test"));

        Publication failed = publications.findByIdAcrossOwners(publicationId).orElseThrow();
        assertEquals(PublicationStatus.FAILED, failed.status());
        assertTrue(failed.failureReason().contains("Media download has failed"), failed.failureReason());
        assertTrue(failed.failureReason().contains("create a new publication"), failed.failureReason());
        assertFalse(createRequests().getFirst().getBodyAsString().contains("alt_text"));
        assertTrue(wiremock.findAll(postRequestedFor(urlPathEqualTo(PUBLISH_PATH))).isEmpty());
    }

    @Test
    void retryAfterAContainerErrorPublishesANewContainer() {
        UUID publicationId = createImagePublication("Retried image", false, uploadImage(12), null);
        String scenario = "failed-image-" + publicationId;
        wiremock.register(post(urlPathEqualTo(MEDIA_PATH))
                .inScenario(scenario)
                .whenScenarioStateIs(Scenario.STARTED)
                .willSetStateTo("failed")
                .willReturn(response(200, "{\"id\":\"dead-image\"}")));
        wiremock.register(post(urlPathEqualTo(MEDIA_PATH))
                .inScenario(scenario)
                .whenScenarioStateIs("failed")
                .willReturn(response(200, "{\"id\":\"second-image\"}")));
        wiremock.register(get(urlPathEqualTo(VERSION + "/dead-image"))
                .willReturn(response(200,
                        "{\"status_code\":\"ERROR\",\"status\":\"Error: Media download has failed\"}")));
        wiremock.register(get(urlPathEqualTo(VERSION + "/second-image"))
                .willReturn(response(200, "{\"status_code\":\"FINISHED\",\"status\":\"Finished\"}")));
        stubRecentMediaEmpty();
        stubPublish("second-image", "second-image-media");
        stubPermalink("second-image-media", "https://www.instagram.com/p/second-image-media/");

        assertEquals(1, dispatcher.dispatchDue("instagram-image-test"));
        publicationService.retry(Owners.admin(), publicationId);
        assertEquals(1, dispatcher.dispatchDue("instagram-image-test"));

        Publication published = publications.findByIdAcrossOwners(publicationId).orElseThrow();
        assertEquals(PublicationStatus.PUBLISHED, published.status(), published.failureReason());
        assertEquals(2, createRequests().size());
        wiremock.verify(1, getRequestedFor(urlPathEqualTo(VERSION + "/dead-image")));
    }

    @Test
    void exhaustedQuotaNeedsAttentionBeforeCreatingTheContainer() {
        UUID publicationId = createImagePublication("Quota full", false, uploadImage(9), null);
        stubQuota(100, 100);

        assertEquals(1, dispatcher.dispatchDue("instagram-image-test"));

        Publication publication = publications.findByIdAcrossOwners(publicationId).orElseThrow();
        assertEquals(PublicationStatus.NEEDS_ATTENTION, publication.status());
        assertTrue(publication.failureReason().contains("quota"), publication.failureReason());
        assertTrue(createRequests().isEmpty());
    }

    @Test
    void rateLimitedContainerCreationWaitsForRetryAfter() {
        UUID publicationId = createImagePublication("Rate limited", false, uploadImage(10), null);
        String scenario = "image-rate-limit";
        wiremock.register(post(urlPathEqualTo(MEDIA_PATH))
                .inScenario(scenario)
                .whenScenarioStateIs(Scenario.STARTED)
                .willSetStateTo("accepted")
                .willReturn(response(429, "{\"error\":{\"message\":\"Application request limit reached\",\"code\":4}}")
                        .withHeader("Retry-After", "120")));
        wiremock.register(post(urlPathEqualTo(MEDIA_PATH))
                .inScenario(scenario)
                .whenScenarioStateIs("accepted")
                .willReturn(response(200, "{\"id\":\"retried-container\"}")));
        stubImageStatus("retried-container", "FINISHED");
        stubRecentMediaEmpty();
        stubPublish("retried-container", "retried-media");
        stubPermalink("retried-media", "https://www.instagram.com/p/retried-media/");

        assertEquals(1, dispatcher.dispatchDue("instagram-image-test"));
        assertEquals(PublicationStatus.PUBLISHING, publications.findByIdAcrossOwners(publicationId).orElseThrow().status());

        clock.advance(Duration.ofSeconds(60));
        dispatcher.dispatchDue("instagram-image-test");
        assertEquals(1, createRequests().size());

        clock.advance(Duration.ofMinutes(10));
        assertEquals(1, dispatcher.dispatchDue("instagram-image-test"));

        Publication published = publications.findByIdAcrossOwners(publicationId).orElseThrow();
        assertEquals(PublicationStatus.PUBLISHED, published.status(), published.failureReason());
        assertEquals(2, createRequests().size());
    }

    @Test
    void refusedImageFailsWithInstagramAnswerAndIsNotRetried() {
        UUID publicationId = createImagePublication("Refused", false, uploadImage(11), null);
        wiremock.register(post(urlPathEqualTo(MEDIA_PATH))
                .willReturn(response(400, "{\"error\":{\"message\":\"The aspect ratio is not supported\","
                        + "\"code\":36003,\"error_subcode\":2207009,"
                        + "\"error_user_msg\":\"Submit an image with a valid aspect ratio.\"}}")));

        assertEquals(1, dispatcher.dispatchDue("instagram-image-test"));
        clock.advance(Duration.ofMinutes(11));
        dispatcher.dispatchDue("instagram-image-test");

        Publication failed = publications.findByIdAcrossOwners(publicationId).orElseThrow();
        assertEquals(PublicationStatus.FAILED, failed.status());
        assertTrue(failed.failureReason().contains("The aspect ratio is not supported"), failed.failureReason());
        assertTrue(failed.failureReason().contains("Submit an image with a valid aspect ratio."),
                failed.failureReason());
        assertFalse(failed.failureReason().contains(ACCESS));
        assertEquals(1, createRequests().size());
    }

    @Test
    void rejectedAiDisclosureFallsBackToAManualTask() {
        UUID publicationId = createImagePublication("AI image", true, uploadImage(12), null);
        wiremock.register(post(urlPathEqualTo(MEDIA_PATH))
                .withRequestBody(containing("is_ai_generated=true"))
                .atPriority(1)
                .willReturn(response(400,
                        "{\"error\":{\"message\":\"Invalid parameter is_ai_generated\",\"code\":100}}")));
        wiremock.register(post(urlPathEqualTo(MEDIA_PATH))
                .willReturn(response(200, "{\"id\":\"unlabelled-container\"}")));
        stubImageStatus("unlabelled-container", "FINISHED");
        stubRecentMediaEmpty();
        stubPublish("unlabelled-container", "unlabelled-media");
        stubPermalink("unlabelled-media", "https://www.instagram.com/p/unlabelled-media/");

        assertEquals(1, dispatcher.dispatchDue("instagram-image-test"));

        Publication published = publications.findByIdAcrossOwners(publicationId).orElseThrow();
        assertEquals(PublicationStatus.PUBLISHED, published.status(), published.failureReason());
        assertEquals(2, createRequests().size());
        assertEquals(1, manualTaskCount(publicationId));
    }

    @Test
    void resumedPublicationAdoptsTheRecentMediaInsteadOfPublishingAgain() {
        String caption = "Already there " + UUID.randomUUID();
        stubRecentMedia("{\"id\":\"earlier-media\",\"caption\":\"" + caption
                + "\",\"timestamp\":\"2026-12-17T10:00:00+0000\"}");

        StepResult.Done resumed = assertInstanceOf(StepResult.Done.class, resumePublish(caption));

        assertEquals("earlier-media", resumed.publicationExternalId());
        assertTrue(wiremock.findAll(postRequestedFor(urlPathEqualTo(PUBLISH_PATH))).isEmpty());
    }

    @Test
    void resumedPublicationWithoutCaptionMatchesMediaWithoutCaption() {
        stubRecentMedia("{\"id\":\"silent-media\",\"timestamp\":\"2026-12-17T10:00:00+0000\"}");

        StepResult.Done resumed = assertInstanceOf(StepResult.Done.class, resumePublish(""));

        assertEquals("silent-media", resumed.publicationExternalId());
        assertTrue(wiremock.findAll(postRequestedFor(urlPathEqualTo(PUBLISH_PATH))).isEmpty());
    }

    @Test
    void captionHashtagMentionAndAltTextLimitsAreEnforced() {
        UUID image = syntheticImage("image/png", 1080, 1080, 1_000);

        assertAccepted("a".repeat(2200), null, image);
        assertRefused("Caption exceeds 2200 characters", "a".repeat(2201), null, image);
        assertAccepted(repeated("#tag", 30), null, image);
        assertRefused("Caption exceeds 30 hashtags", repeated("#tag", 31), null, image);
        assertAccepted(repeated("@friend", 20) + " mail me at someone@example.com", null, image);
        assertRefused("Caption exceeds 20 @ mentions", repeated("@friend", 21), null, image);
        assertAccepted("Alt", "a".repeat(1000), image);
        assertRefused("Alt text exceeds 1000 characters", "Alt", "a".repeat(1001), image);
    }

    @Test
    void imageCountTypeShapeAndSizeLimitsAreEnforced() {
        UUID square = syntheticImage("image/jpeg", 1080, 1080, 8L * 1024 * 1024);

        assertAccepted("Caption", null, square);
        assertAccepted("Caption", null, syntheticImage("image/png", 1080, 1350, 1_000));
        assertAccepted("Caption", null, syntheticImage("image/png", 1910, 1000, 1_000));
        assertRefused("Media item count 2 exceeds maximum 1", "Caption", null, square,
                syntheticImage("image/png", 1080, 1080, 1_000));
        assertRefused("requires exactly one PNG or JPEG image", "Caption", null);
        assertRefused("is not accepted", "Caption", null, syntheticImage("video/mp4", 1080, 1080, 1_000));
        assertRefused("below minimum", "Caption", null, syntheticImage("image/png", 1000, 1300, 1_000));
        assertRefused("exceeds maximum", "Caption", null, syntheticImage("image/png", 2000, 1000, 1_000));
        assertRefused("at least 320 pixels wide", "Caption", null, syntheticImage("image/png", 319, 319, 1_000));
        assertRefused("no larger than 8 MiB", "Caption", null,
                syntheticImage("image/jpeg", 1080, 1080, 8L * 1024 * 1024 + 1));
        assertRefused("exceeds limit", "Caption", null,
                syntheticImage("image/png", 1080, 1080, 30L * 1024 * 1024 + 1));
    }

    @Test
    void altTextIsRefusedOnOtherFormats() {
        UUID image = syntheticImage("image/png", 1080, 1080, 1_000);
        List<PublicationItem> items = List.of(item("Caption", "Alt", image));

        DomainException refusal = assertThrows(DomainException.class,
                () -> validator.validateContent(Owners.admin(), PublicationFormat.INSTAGRAM_CAROUSEL, items));

        assertTrue(refusal.getMessage().contains("only supported for INSTAGRAM_IMAGE"), refusal.getMessage());
    }

    private StepResult resumePublish(String caption) {
        UUID publicationId = createImagePublication(caption, false, uploadImage(13), null);
        Publication publication = publications.findByIdAcrossOwners(publicationId).orElseThrow()
                .transitionTo(PublicationStatus.PUBLISHING, T0);
        publications.save(publication);
        PublicationStep create = PublicationStep.pending(UUID.randomUUID(), publicationId, 0,
                "create-image:0", T0).markDone("resume-image", null, T0);
        PublicationStep poll = PublicationStep.pending(UUID.randomUUID(), publicationId, 1,
                "poll-image:0", T0).markDone("resume-image", "FINISHED", T0);
        PublicationStep publish = PublicationStep.pending(UUID.randomUUID(), publicationId, 2,
                "publish-image:0", T0).markInProgress(T0);
        return imagePublisher.execute(new StepContext(publication, publish, List.of(create, poll, publish),
                manualTasks));
    }

    private void stubRecentMedia(String media) {
        wiremock.register(get(urlPathEqualTo(MEDIA_PATH))
                .willReturn(response(200, "{\"data\":[" + media + "]}")));
    }

    private void stubImageStatus(String containerId, String... statuses) {
        String state = Scenario.STARTED;
        for (int i = 0; i < statuses.length; i++) {
            var request = get(urlPathEqualTo(VERSION + "/" + containerId))
                    .withQueryParam("fields", equalTo("status_code,status"))
                    .inScenario("image-status-" + containerId)
                    .whenScenarioStateIs(state);
            if (i < statuses.length - 1) {
                state = "poll-" + (i + 1);
                request = request.willSetStateTo(state);
            }
            wiremock.register(request.willReturn(response(200, "{\"status_code\":\"" + statuses[i] + "\"}")));
        }
    }

    private List<LoggedRequest> createRequests() {
        return wiremock.findAll(postRequestedFor(urlPathEqualTo(MEDIA_PATH)));
    }

    private UUID syntheticImage(String contentType, int width, int height, long sizeBytes) {
        UUID id = UUID.randomUUID();
        String sha256 = (id.toString() + UUID.randomUUID()).replace("-", "");
        mediaAssets.save(new MediaAsset(id, Owners.admin(), sha256, "synthetic", contentType, sizeBytes, width, height, null,
                "synthetic/" + sha256, T0));
        syntheticAssets.add(id);
        return id;
    }

    private void assertAccepted(String caption, String altText, UUID... assets) {
        assertDoesNotThrow(() -> validator.validateContent(Owners.admin(), PublicationFormat.INSTAGRAM_IMAGE,
                List.of(item(caption, altText, assets))));
    }

    private void assertRefused(String expected, String caption, String altText, UUID... assets) {
        List<PublicationItem> items = List.of(item(caption, altText, assets));

        DomainException refusal = assertThrows(DomainException.class,
                () -> validator.validateContent(Owners.admin(), PublicationFormat.INSTAGRAM_IMAGE, items));

        assertTrue(refusal.getMessage().contains(expected), refusal.getMessage());
    }

    private static PublicationItem item(String caption, String altText, UUID... assets) {
        List<PublicationItemMedia> media = IntStream.range(0, assets.length)
                .mapToObj(position -> new PublicationItemMedia(assets[position], position, MediaRole.PRIMARY))
                .toList();
        return new PublicationItem(UUID.randomUUID(), 0, null, caption, media, altText);
    }

    private static String repeated(String word, int count) {
        return IntStream.range(0, count).mapToObj(index -> word).collect(Collectors.joining(" "));
    }

    private static ResponseDefinitionBuilder response(int status, String body) {
        return aResponse().withStatus(status).withHeader("Content-Type", "application/json").withBody(body);
    }
}
