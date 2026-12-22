package dev.omatheusmesmo.ahem.adapter.out.network.instagram;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.containing;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder;

import dev.omatheusmesmo.ahem.application.tenancy.AcrossOwners;
import dev.omatheusmesmo.ahem.domain.Publication;
import dev.omatheusmesmo.ahem.domain.PublicationFormat;
import dev.omatheusmesmo.ahem.domain.PublicationStatus;
import dev.omatheusmesmo.ahem.support.OAuthTestResource;
import io.quarkiverse.wiremock.devservice.ConnectWireMock;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;

/** The duplicate check on an account whose recent media page is full (#168). */
@AcrossOwners
@QuarkusTest
@QuarkusTestResource(OAuthTestResource.class)
@ConnectWireMock(restClient = "instagram-graph")
@TestProfile(InstagramCarouselPublisherTest.InstagramPublisherProfile.class)
class InstagramFullRecentMediaPageTest extends InstagramCarouselPublisherTestSupport {

    @ParameterizedTest
    @EnumSource(names = { "INSTAGRAM_IMAGE", "INSTAGRAM_CAROUSEL", "INSTAGRAM_REEL" })
    void aFullPageOfOlderPostsIsPublished(PublicationFormat format) {
        String caption = "Busy account " + UUID.randomUUID();
        UUID publicationId = createReadyContainer(format, caption);
        stubRecentMediaPage(InstagramMediaPages.entries(InstagramMediaPages.PAGE_SIZE, T0.minus(Duration.ofHours(1)),
                Duration.ofHours(1)));
        stubPublish("full-page-container", "new-media");
        stubPermalink("new-media", "https://www.instagram.com/p/new-media/");

        dispatchUntilPublishStep(format);

        Publication published = publications.findByIdAcrossOwners(publicationId).orElseThrow();
        assertEquals(PublicationStatus.PUBLISHED, published.status(), published.failureReason());
        assertEquals("new-media", published.externalId());
        wiremock.verify(1, getRequestedFor(urlPathEqualTo(MEDIA_PATH)));
        wiremock.verify(1, postRequestedFor(urlPathEqualTo(PUBLISH_PATH))
                .withRequestBody(containing("creation_id=full-page-container")));
    }

    @ParameterizedTest
    @EnumSource(names = { "INSTAGRAM_IMAGE", "INSTAGRAM_CAROUSEL", "INSTAGRAM_REEL" })
    void aFullPageStillInsideTheWindowNeedsAttention(PublicationFormat format) {
        UUID publicationId = createReadyContainer(format, "Burst " + UUID.randomUUID());
        stubRecentMediaPage(InstagramMediaPages.entries(InstagramMediaPages.PAGE_SIZE, T0, Duration.ofSeconds(1)));

        dispatchUntilPublishStep(format);

        Publication refused = publications.findByIdAcrossOwners(publicationId).orElseThrow();
        assertEquals(PublicationStatus.NEEDS_ATTENTION, refused.status(), refused.failureReason());
        assertTrue(refused.failureReason().contains("full recent-media page"), refused.failureReason());
        assertTrue(wiremock.findAll(postRequestedFor(urlPathEqualTo(PUBLISH_PATH))).isEmpty());
    }

    @ParameterizedTest
    @EnumSource(names = { "INSTAGRAM_IMAGE", "INSTAGRAM_CAROUSEL", "INSTAGRAM_REEL" })
    void aMatchingCaptionOnAFullPageIsAdopted(PublicationFormat format) {
        String caption = "Already on the busy account " + UUID.randomUUID();
        UUID publicationId = createReadyContainer(format, caption);
        List<String> entries = InstagramMediaPages.entries(InstagramMediaPages.PAGE_SIZE - 1,
                T0.minus(Duration.ofHours(1)), Duration.ofHours(1));
        entries.add(40, InstagramMediaPages.entry("earlier-media", caption, T0.minus(Duration.ofMinutes(1))));
        stubRecentMediaPage(entries);
        stubPermalink("earlier-media", "https://www.instagram.com/p/earlier-media/");

        dispatchUntilPublishStep(format);

        Publication adopted = publications.findByIdAcrossOwners(publicationId).orElseThrow();
        assertEquals(PublicationStatus.PUBLISHED, adopted.status(), adopted.failureReason());
        assertEquals("earlier-media", adopted.externalId());
        assertTrue(wiremock.findAll(postRequestedFor(urlPathEqualTo(PUBLISH_PATH))).isEmpty());
    }

    private UUID createReadyContainer(PublicationFormat format, String caption) {
        return switch (format) {
            case INSTAGRAM_IMAGE -> {
                UUID publicationId = createImagePublication(caption, false, uploadImage(51), null);
                stubContainerCreate("full-page-container");
                stubContainerStatus("full-page-container", "status_code,status");
                yield publicationId;
            }
            case INSTAGRAM_CAROUSEL -> {
                List<UUID> assets = List.of(uploadImage(52), uploadImage(53));
                UUID publicationId = createPublication(caption, false, assets);
                stubChildCreate(assets.getFirst(), publicationId, "full-page-child-1");
                stubChildCreate(assets.getLast(), publicationId, "full-page-child-2");
                stubChildStatus("full-page-child-1", "FINISHED");
                stubChildStatus("full-page-child-2", "FINISHED");
                stubCarouselCreate(List.of("full-page-child-1", "full-page-child-2"), false, "full-page-container");
                stubChildStatus("full-page-container", "FINISHED");
                yield publicationId;
            }
            case INSTAGRAM_REEL -> {
                UUID publicationId = createReelPublication(caption, false, uploadReelVideo(), null);
                stubContainerCreate("full-page-container");
                stubContainerStatus("full-page-container", "status_code,status");
                yield publicationId;
            }
            default -> throw new IllegalArgumentException("Not an Instagram format: " + format);
        };
    }

    private void dispatchUntilPublishStep(PublicationFormat format) {
        assertEquals(1, dispatcher.dispatchDue("instagram-full-page-test"));
        if (format == PublicationFormat.INSTAGRAM_REEL) {
            clock.advance(Duration.ofSeconds(1));
            assertEquals(1, dispatcher.dispatchDue("instagram-full-page-test"));
        }
    }

    private void stubContainerCreate(String containerId) {
        wiremock.register(post(urlPathEqualTo(MEDIA_PATH)).willReturn(json("{\"id\":\"" + containerId + "\"}")));
    }

    private void stubContainerStatus(String containerId, String fields) {
        wiremock.register(get(urlPathEqualTo(VERSION + "/" + containerId))
                .withQueryParam("fields", equalTo(fields))
                .willReturn(json("{\"status_code\":\"FINISHED\"}")));
    }

    private void stubRecentMediaPage(List<String> entries) {
        wiremock.register(get(urlPathEqualTo(MEDIA_PATH))
                .withQueryParam("fields", equalTo("id,caption,timestamp"))
                .withQueryParam("limit", equalTo(String.valueOf(InstagramMediaPages.PAGE_SIZE)))
                .willReturn(json(InstagramMediaPages.page(entries))));
    }

    private static ResponseDefinitionBuilder json(String body) {
        return aResponse().withStatus(200).withHeader("Content-Type", "application/json").withBody(body);
    }
}
