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
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;

import jakarta.ws.rs.core.MediaType;

import org.junit.jupiter.api.Test;

import com.github.tomakehurst.wiremock.stubbing.Scenario;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;

import dev.omatheusmesmo.ahem.application.publishing.StepContext;
import dev.omatheusmesmo.ahem.application.publishing.StepResult;
import dev.omatheusmesmo.ahem.application.tenancy.AcrossOwners;
import dev.omatheusmesmo.ahem.domain.Publication;
import dev.omatheusmesmo.ahem.domain.PublicationStatus;
import dev.omatheusmesmo.ahem.domain.PublicationStep;
import dev.omatheusmesmo.ahem.support.OAuthTestResource;
import dev.omatheusmesmo.ahem.support.Owners;
import io.quarkiverse.wiremock.devservice.ConnectWireMock;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import io.restassured.response.Response;

@AcrossOwners
@QuarkusTest
@QuarkusTestResource(OAuthTestResource.class)
@ConnectWireMock(restClient = "instagram-graph")
@TestProfile(InstagramCarouselPublisherTest.InstagramPublisherProfile.class)
class InstagramCarouselPublisherTest extends InstagramCarouselPublisherTestSupport {

    @Test
    void twoSlideCarouselKeepsSignedJpegAvailableWhilePublishing() {
        List<UUID> assets = uploadImages(2);
        String caption = "Two slide AI carousel " + UUID.randomUUID();
        UUID publicationId = createPublication(caption, true, assets);
        List<String> childIds = List.of("child-1", "child-2");
        stubSuccessfulCarousel(publicationId, assets, childIds, true, "carousel-1", "media-1",
                "https://www.instagram.com/p/media-1/");
        stubChildStatusSequence(childIds.getFirst(), List.of("IN_PROGRESS", "FINISHED"));

        assertEquals(1, dispatcher.dispatchDue("instagram-test"));
        assertEquals(PublicationStatus.PUBLISHING, publications.findByIdAcrossOwners(publicationId).orElseThrow().status());

        String imageUrl = formValue(childRequests().getFirst(), "image_url");
        assertTrue(imageUrl.startsWith("http://localhost:8080/public/media/"));
        Response mediaResponse = given().when().get(URI.create(imageUrl).getPath());
        mediaResponse.then().statusCode(200).contentType("image/jpeg");
        byte[] jpeg = mediaResponse.asByteArray();
        assertEquals(0xFF, jpeg[0] & 0xFF);
        assertEquals(0xD8, jpeg[1] & 0xFF);

        clock.advance(Duration.ofSeconds(2));
        assertEquals(1, dispatcher.dispatchDue("instagram-test"));

        Publication published = publications.findByIdAcrossOwners(publicationId).orElseThrow();
        assertEquals(PublicationStatus.PUBLISHED, published.status(), published.failureReason());
        assertEquals("media-1", published.externalId());
        assertEquals("https://www.instagram.com/p/media-1/", published.permalink());
        assertEquals(2, childRequests().size());
        childRequests().forEach(request -> assertTrue(request.getBodyAsString().contains("is_ai_generated=true")));
        wiremock.verify(postRequestedFor(urlPathEqualTo(MEDIA_PATH))
                .withRequestBody(containing("media_type=CAROUSEL"))
                .withRequestBody(containing("is_ai_generated=true")));
        wiremock.verify(1, postRequestedFor(urlPathEqualTo(PUBLISH_PATH))
                .withRequestBody(containing("creation_id=carousel-1")));
    }

    @Test
    void nineSlidesPreserveOrderAndOmitAiDisclosureWhenUnflagged() {
        List<UUID> assets = uploadImages(9);
        String caption = "Nine slide carousel " + UUID.randomUUID();
        UUID publicationId = createPublication(caption, false, assets);
        List<String> childIds = IntStream.range(0, 9)
                .mapToObj(index -> "child-" + (index + 1))
                .toList();
        stubSuccessfulCarousel(publicationId, assets, childIds, false, "carousel-nine", "media-nine",
                "https://www.instagram.com/p/media-nine/");

        assertEquals(1, dispatcher.dispatchDue("instagram-test"));

        Publication published = publications.findByIdAcrossOwners(publicationId).orElseThrow();
        assertEquals(PublicationStatus.PUBLISHED, published.status(), published.failureReason());
        List<LoggedRequest> requests = childRequests();
        assertEquals(9, requests.size());
        for (int i = 0; i < assets.size(); i++) {
            assertEquals(issueUrl(assets.get(i), publicationId), formValue(requests.get(i), "image_url"));
            assertFalse(requests.get(i).getBodyAsString().contains("is_ai_generated"));
        }
        wiremock.verify(postRequestedFor(urlPathEqualTo(MEDIA_PATH))
                .withRequestBody(containing("media_type=CAROUSEL"))
                .withRequestBody(containing("children=" + encoded(String.join(",", childIds)))));
        wiremock.verify(1, postRequestedFor(urlPathEqualTo(PUBLISH_PATH))
                .withRequestBody(containing("creation_id=carousel-nine")));
        wiremock.verify(1, getRequestedFor(urlPathEqualTo("/v27.0/media-nine"))
                .withQueryParam("fields", equalTo("permalink")));
        assertTrue(wiremock.findAll(postRequestedFor(urlPathEqualTo(MEDIA_PATH))
                .withRequestBody(containing("media_type=CAROUSEL"))).getFirst().getBodyAsString()
                .contains("caption=" + encoded(caption)));
    }

    @Test
    void oneImageUsesSingleContainerAndDisclosesAiWhenFlagged() {
        UUID asset = uploadImage(42);
        String caption = "Single image " + UUID.randomUUID();
        UUID publicationId = createPublication(caption, true, List.of(asset));
        stubSingleImageCreate(asset, publicationId, caption, true, "single-container");
        stubChildStatus("single-container", "FINISHED");
        stubRecentMediaEmpty();
        stubPublish("single-container", "single-media");
        stubPermalink("single-media", "https://www.instagram.com/p/single-media/");

        assertEquals(1, dispatcher.dispatchDue("instagram-test"));

        Publication published = publications.findByIdAcrossOwners(publicationId).orElseThrow();
        assertEquals(PublicationStatus.PUBLISHED, published.status());
        assertEquals(1, wiremock.findAll(postRequestedFor(urlPathEqualTo(MEDIA_PATH))).size());
        String body = wiremock.findAll(postRequestedFor(urlPathEqualTo(MEDIA_PATH))).getFirst().getBodyAsString();
        assertTrue(body.contains("is_ai_generated=true"));
        assertFalse(body.contains("is_carousel_item"));
        assertFalse(body.contains("media_type=CAROUSEL"));
    }

    @Test
    void exhaustedQuotaNeedsAttentionBeforeCreatingAnyContainer() {
        UUID publicationId = createPublication("Quota full", false, uploadImages(2));
        stubQuota(100, 100);

        assertEquals(1, dispatcher.dispatchDue("instagram-test"));

        Publication publication = publications.findByIdAcrossOwners(publicationId).orElseThrow();
        assertEquals(PublicationStatus.NEEDS_ATTENTION, publication.status());
        assertTrue(publication.failureReason().toLowerCase().contains("quota"));
        assertTrue(wiremock.findAll(postRequestedFor(urlPathEqualTo(MEDIA_PATH))).isEmpty());
        assertTrue(wiremock.findAll(postRequestedFor(urlPathEqualTo(PUBLISH_PATH))).isEmpty());
    }

    @Test
    void childWaitsForTwoPollsBeforeContinuing() {
        List<UUID> assets = uploadImages(2);
        UUID publicationId = createPublication("Wait twice", false, assets);
        List<String> childIds = List.of("wait-child-1", "wait-child-2");
        stubSuccessfulCarousel(publicationId, assets, childIds, false, "wait-carousel", "wait-media",
                "https://www.instagram.com/p/wait-media/");
        stubChildStatusSequence(childIds.getFirst(), List.of("IN_PROGRESS", "IN_PROGRESS", "FINISHED"));

        assertEquals(1, dispatcher.dispatchDue("instagram-test"));
        assertEquals(PublicationStatus.PUBLISHING, publications.findByIdAcrossOwners(publicationId).orElseThrow().status());
        assertEquals(1, wiremock.findAll(getRequestedFor(urlPathEqualTo("/v27.0/" + childIds.getFirst()))).size());

        clock.advance(Duration.ofSeconds(2));
        assertEquals(1, dispatcher.dispatchDue("instagram-test"));
        assertEquals(PublicationStatus.PUBLISHING, publications.findByIdAcrossOwners(publicationId).orElseThrow().status());

        clock.advance(Duration.ofSeconds(2));
        assertEquals(1, dispatcher.dispatchDue("instagram-test"));

        Publication published = publications.findByIdAcrossOwners(publicationId).orElseThrow();
        assertEquals(PublicationStatus.PUBLISHED, published.status(), published.failureReason());
        assertEquals(3, wiremock.findAll(getRequestedFor(urlPathEqualTo("/v27.0/" + childIds.getFirst()))).size());
    }

    @Test
    void childErrorFailsPublicationWithoutCreatingCarousel() {
        List<UUID> assets = uploadImages(2);
        UUID publicationId = createPublication("Child error", false, assets);
        stubChildCreate(assets.getFirst(), publicationId, "error-child");
        stubChildStatus("error-child", "ERROR");

        assertEquals(1, dispatcher.dispatchDue("instagram-test"));

        assertEquals(PublicationStatus.FAILED, publications.findByIdAcrossOwners(publicationId).orElseThrow().status());
        assertTrue(wiremock.findAll(postRequestedFor(urlPathEqualTo(MEDIA_PATH))
                .withRequestBody(containing("media_type=CAROUSEL"))).isEmpty());
        assertTrue(wiremock.findAll(postRequestedFor(urlPathEqualTo(PUBLISH_PATH))).isEmpty());
    }

    @Test
    void retryAfterAChildErrorStartsAgainWithNewContainers() {
        List<UUID> assets = uploadImages(2);
        UUID publicationId = createPublication("Retried carousel", false, assets);
        stubChildCreate(assets.getFirst(), publicationId, "dead-child");
        stubChildStatus("dead-child", "ERROR");

        assertEquals(1, dispatcher.dispatchDue("instagram-test"));
        stubSuccessfulCarousel(publicationId, assets, List.of("new-child-1", "new-child-2"), false,
                "new-carousel", "new-media", "https://www.instagram.com/p/new-media/");
        publicationService.retry(Owners.admin(), publicationId);
        assertEquals(1, dispatcher.dispatchDue("instagram-test"));

        Publication published = publications.findByIdAcrossOwners(publicationId).orElseThrow();
        assertEquals(PublicationStatus.PUBLISHED, published.status(), published.failureReason());
        assertEquals("new-media", published.externalId());
        wiremock.verify(1, getRequestedFor(urlPathEqualTo(VERSION + "/dead-child")));
    }

    @Test
    void expiredContainerOnInitialPollFailsPublication() {
        List<UUID> assets = uploadImages(2);
        UUID publicationId = createPublication("Initial expiration", false, assets);
        stubChildCreate(assets.getFirst(), publicationId, "initially-expired-child");
        stubChildStatus("initially-expired-child", "EXPIRED");

        assertEquals(1, dispatcher.dispatchDue("instagram-test"));

        assertEquals(PublicationStatus.FAILED, publications.findByIdAcrossOwners(publicationId).orElseThrow().status());
        assertTrue(wiremock.findAll(postRequestedFor(urlPathEqualTo(MEDIA_PATH))
                .withRequestBody(containing("media_type=CAROUSEL"))).isEmpty());
        assertTrue(wiremock.findAll(postRequestedFor(urlPathEqualTo(PUBLISH_PATH))).isEmpty());
    }

    @Test
    void expiredChildRestartsFromFirstSlideAndRechecksQuota() {
        List<UUID> assets = uploadImages(2);
        UUID publicationId = createPublication("Expired child", false, assets);
        String firstFilename = uploadedFilename(assets.getFirst());
        wiremock.register(post(urlPathEqualTo(MEDIA_PATH))
                .withRequestBody(containing("is_carousel_item=true"))
                .withRequestBody(containing("image_url="))
                .withRequestBody(containing(firstFilename))
                .inScenario("rebuild-first-child")
                .whenScenarioStateIs(Scenario.STARTED)
                .willSetStateTo("rebuild")
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", MediaType.APPLICATION_JSON)
                        .withBody("{\"id\":\"expired-child\"}")));
        wiremock.register(post(urlPathEqualTo(MEDIA_PATH))
                .withRequestBody(containing("is_carousel_item=true"))
                .withRequestBody(containing("image_url="))
                .withRequestBody(containing(firstFilename))
                .inScenario("rebuild-first-child")
                .whenScenarioStateIs("rebuild")
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", MediaType.APPLICATION_JSON)
                        .withBody("{\"id\":\"rebuilt-child-1\"}")));
        stubChildCreate(assets.get(1), publicationId, "rebuilt-child-2");
        stubChildStatusSequence("expired-child", List.of("IN_PROGRESS", "EXPIRED"));
        stubChildStatus("rebuilt-child-1", "FINISHED");
        stubChildStatus("rebuilt-child-2", "FINISHED");
        stubCarouselCreate(List.of("rebuilt-child-1", "rebuilt-child-2"), false, "rebuilt-carousel");
        stubChildStatus("rebuilt-carousel", "FINISHED");
        stubRecentMediaEmpty();
        stubPublish("rebuilt-carousel", "rebuilt-media");
        stubPermalink("rebuilt-media", "https://www.instagram.com/p/rebuilt-media/");

        assertEquals(1, dispatcher.dispatchDue("instagram-test"));
        assertEquals(PublicationStatus.PUBLISHING, publications.findByIdAcrossOwners(publicationId).orElseThrow().status());

        clock.advance(Duration.ofHours(24).plusSeconds(3));
        assertEquals(1, dispatcher.dispatchDue("instagram-test"));

        assertEquals(PublicationStatus.PUBLISHED, publications.findByIdAcrossOwners(publicationId).orElseThrow().status());
        List<LoggedRequest> childRequests = childRequests();
        assertEquals(3, childRequests.size());
        assertTrue(formValue(childRequests.get(0), "image_url").endsWith("/" + firstFilename));
        assertTrue(formValue(childRequests.get(1), "image_url").endsWith("/" + firstFilename));
        wiremock.verify(2, getRequestedFor(urlPathEqualTo(QUOTA_PATH)));
        wiremock.verify(postRequestedFor(urlPathEqualTo(MEDIA_PATH))
                .withRequestBody(containing("children=" + encoded("rebuilt-child-1,rebuilt-child-2"))));
    }

    @Test
    void retryAfterUnrecordedPublishFindsRecentMediaInsteadOfPublishingTwice() {
        String caption = "Crash-safe caption " + UUID.randomUUID();
        UUID publicationId = createPublication(caption, false, List.of());
        Publication publication = publications.findByIdAcrossOwners(publicationId).orElseThrow()
                .transitionTo(PublicationStatus.PUBLISHING, T0);
        publications.save(publication);
        PublicationStep createCarousel = PublicationStep.pending(UUID.randomUUID(), publicationId, 0,
                "create-carousel:0", T0).markDone("resume-carousel", null, T0);
        PublicationStep pollCarousel = PublicationStep.pending(UUID.randomUUID(), publicationId, 1,
                "poll-carousel:0", T0).markDone("resume-carousel", "FINISHED", T0);
        PublicationStep publish = PublicationStep.pending(UUID.randomUUID(), publicationId, 2,
                "publish-carousel:0", T0).markInProgress(T0);
        StepContext context = new StepContext(publication, publish, List.of(createCarousel, pollCarousel, publish),
                manualTasks);
        String scenario = "media-already-published";
        wiremock.register(get(urlPathEqualTo("/v27.0/" + IG_USER_ID + "/media"))
                .inScenario(scenario)
                .whenScenarioStateIs(Scenario.STARTED)
                .willSetStateTo("published")
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", MediaType.APPLICATION_JSON)
                        .withBody("{\"data\":[]}")));
        wiremock.register(get(urlPathEqualTo("/v27.0/" + IG_USER_ID + "/media"))
                .inScenario(scenario)
                .whenScenarioStateIs("published")
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", MediaType.APPLICATION_JSON)
                        .withBody("{\"data\":[{\"id\":\"resume-media\",\"caption\":\""
                                + caption + "\",\"timestamp\":\"2026-12-17T10:00:00+0000\"}]}")));
        stubPublish("resume-carousel", "resume-media");

        StepResult firstAttempt = publisher.execute(context);
        assertInstanceOf(StepResult.Done.class, firstAttempt);
        StepResult retry = publisher.execute(context);
        StepResult.Done resumed = assertInstanceOf(StepResult.Done.class, retry);

        assertEquals("resume-media", resumed.publicationExternalId());
        assertEquals(2, wiremock.findAll(getRequestedFor(urlPathEqualTo("/v27.0/" + IG_USER_ID + "/media"))).size());
        assertEquals(1, wiremock.findAll(postRequestedFor(urlPathEqualTo(PUBLISH_PATH))).size());
    }

    public static final class InstagramPublisherProfile implements QuarkusTestProfile {

        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of("quarkus.rest-client.instagram-unified.url",
                    "http://localhost:${quarkus.wiremock.devservices.port}/unified",

                    "quarkus.arc.exclude-types",
                    "dev.omatheusmesmo.ahem.support.FakePublisher,dev.omatheusmesmo.ahem.support.FakeOAuthProvider,dev.omatheusmesmo.ahem.adapter.out.network.x.XOAuthProvider,dev.omatheusmesmo.ahem.adapter.out.network.x.XPublisher,dev.omatheusmesmo.ahem.adapter.out.network.linkedin.LinkedInOAuthProvider,dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramOAuthProvider,dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramAccountHealthEnricher",
                    "ahem.scheduler.max-waits", "100",
                    "ahem.networks.instagram.reel-poll-interval", "1s",
                    "ahem.networks.instagram.share-to-feed", "false",
                    "ahem.networks.instagram.reel-thumb-offset-ms", "1500");
        }
    }
}
