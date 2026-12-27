package dev.omatheusmesmo.ahem.adapter.out.network.instagram;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.containing;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import javax.imageio.ImageIO;

import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;

import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder;
import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.stubbing.Scenario;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;

import dev.omatheusmesmo.ahem.application.content.PublicationService;
import dev.omatheusmesmo.ahem.application.media.MediaService;
import dev.omatheusmesmo.ahem.application.media.MediaVariantService;
import dev.omatheusmesmo.ahem.application.port.CredentialVault;
import dev.omatheusmesmo.ahem.application.port.PublicMediaLinks;
import dev.omatheusmesmo.ahem.application.port.PublicationRepository;
import dev.omatheusmesmo.ahem.application.port.SocialAccountRepository;
import dev.omatheusmesmo.ahem.application.publishing.PublicationDispatcher;
import dev.omatheusmesmo.ahem.application.task.ManualTasks;
import dev.omatheusmesmo.ahem.domain.AccountStatus;
import dev.omatheusmesmo.ahem.domain.CredentialKind;
import dev.omatheusmesmo.ahem.domain.MediaRole;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Publication;
import dev.omatheusmesmo.ahem.domain.PublicationFormat;
import dev.omatheusmesmo.ahem.domain.PublicationItem;
import dev.omatheusmesmo.ahem.domain.PublicationItemMedia;
import dev.omatheusmesmo.ahem.domain.PublicationStatus;
import dev.omatheusmesmo.ahem.domain.Secret;
import dev.omatheusmesmo.ahem.domain.SocialAccount;
import dev.omatheusmesmo.ahem.support.MediaFixtures;
import dev.omatheusmesmo.ahem.support.MutableClock;
import dev.omatheusmesmo.ahem.support.Owners;
import io.quarkus.narayana.jta.QuarkusTransaction;

abstract class InstagramCarouselPublisherTestSupport {

    static final Instant T0 = Instant.parse("2026-12-17T10:00:00Z");
    static final String ACCESS = "instagram-test-access-token";
    static final String VERSION = "/v27.0";
    static final String IG_USER_ID = "ig-user-1";
    static final String MEDIA_PATH = VERSION + "/" + IG_USER_ID + "/media";
    static final String QUOTA_PATH = VERSION + "/" + IG_USER_ID + "/content_publishing_limit";
    static final String PUBLISH_PATH = VERSION + "/" + IG_USER_ID + "/media_publish";

    WireMock wiremock;

    @Inject
    PublicationDispatcher dispatcher;

    @Inject
    PublicationRepository publications;

    @Inject
    SocialAccountRepository accounts;

    @Inject
    CredentialVault vault;

    @Inject
    MediaService mediaService;

    @Inject
    PublicMediaLinks publicMediaLinks;

    @Inject
    InstagramCarouselPublisher publisher;

    @Inject
    ManualTasks manualTasks;

    @Inject
    MutableClock clock;

    @Inject
    PublicationService publicationService;

    @Inject
    EntityManager entityManager;

    UUID accountId;
    private final List<UUID> uploadedMedia = new ArrayList<>();
    private final Map<UUID, String> uploadedFilenames = new HashMap<>();

    @BeforeEach
    void setUpInstagramPublisher() {
        wiremock.resetMappings();
        wiremock.resetRequests();
        clock.fix(T0);
        uploadedMedia.clear();
        uploadedFilenames.clear();
        accountId = seedAccount();
        stubQuota(0, 100);
        stubRefusalOfAnAiLabelOnASlide();
    }

    @AfterEach
    void tearDownInstagramPublisher() {
        clock.reset();
        if (accountId != null) {
            QuarkusTransaction.requiringNew().run(() -> {
                entityManager.createNativeQuery("delete from publication where account_id = :id")
                        .setParameter("id", accountId).executeUpdate();
                entityManager.createNativeQuery("delete from credential where account_id = :id")
                        .setParameter("id", accountId).executeUpdate();
                entityManager.createNativeQuery("delete from social_account where id = :id")
                        .setParameter("id", accountId).executeUpdate();
            });
        }
        uploadedMedia.forEach(id -> mediaService.delete(Owners.admin(), id));
        accountId = null;
    }

    UUID seedAccount() {
        UUID id = UUID.randomUUID();
        accounts.save(new SocialAccount(id, Owners.admin(), Network.INSTAGRAM, IG_USER_ID, "@publisher", "Publisher",
                AccountStatus.ACTIVE, T0, T0));
        vault.store(id, CredentialKind.ACCESS_TOKEN, Secret.of(ACCESS), T0.plus(Duration.ofDays(30)));
        return id;
    }

    UUID uploadImage(int marker) {
        BufferedImage image = new BufferedImage(1080, 1080, BufferedImage.TYPE_INT_RGB);
        image.setRGB(0, 0, marker & 0x00FFFFFF);
        try (ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            if (!ImageIO.write(image, "png", output)) {
                throw new IllegalStateException("PNG writer is unavailable");
            }
            MediaService.UploadOutcome uploaded = mediaService.upload(Owners.admin(),
                    new ByteArrayInputStream(output.toByteArray()), "slide-" + marker + ".png");
            uploadedMedia.add(uploaded.asset().id());
            uploadedFilenames.put(uploaded.asset().id(), "slide-" + marker + ".jpg");
            return uploaded.asset().id();
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        } finally {
            image.flush();
        }
    }

    List<UUID> uploadImages(int count) {
        List<UUID> images = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            images.add(uploadImage(i + 1));
        }
        return List.copyOf(images);
    }

    UUID uploadReelVideo() {
        MediaService.UploadOutcome uploaded = mediaService.upload(Owners.admin(),
                new ByteArrayInputStream(MediaFixtures.mp4Header(1080, 1920, 1000, 30_000)), "reel.mp4");
        uploadedMedia.add(uploaded.asset().id());
        return uploaded.asset().id();
    }

    UUID uploadReelCover() {
        MediaService.UploadOutcome uploaded = mediaService.upload(Owners.admin(),
                new ByteArrayInputStream(MediaFixtures.transparentPng(1080, 1920)), "reel-cover.png");
        uploadedMedia.add(uploaded.asset().id());
        return uploaded.asset().id();
    }

    UUID createPublication(String caption, boolean aiGenerated, List<UUID> assets) {
        List<PublicationItemMedia> attachments = new ArrayList<>(assets.size());
        for (int i = 0; i < assets.size(); i++) {
            attachments.add(new PublicationItemMedia(assets.get(i), i, MediaRole.PRIMARY));
        }
        UUID id = UUID.randomUUID();
        PublicationItem item = new PublicationItem(UUID.randomUUID(), 0, null, caption, attachments);
        Publication publication = Publication.draft(id, Owners.admin(), null, accountId, PublicationFormat.INSTAGRAM_CAROUSEL,
                aiGenerated, List.of(item), T0)
                .scheduledFor(T0, T0)
                .transitionTo(PublicationStatus.SCHEDULED, T0)
                .transitionTo(PublicationStatus.APPROVED, T0);
        publications.save(publication);
        return id;
    }

    UUID createImagePublication(String caption, boolean aiGenerated, UUID assetId, String altText) {
        UUID id = UUID.randomUUID();
        PublicationItem item = new PublicationItem(UUID.randomUUID(), 0, null, caption,
                List.of(new PublicationItemMedia(assetId, 0, MediaRole.PRIMARY)), altText);
        Publication publication = Publication.draft(id, Owners.admin(), null, accountId, PublicationFormat.INSTAGRAM_IMAGE,
                aiGenerated, List.of(item), T0)
                .scheduledFor(T0, T0)
                .transitionTo(PublicationStatus.SCHEDULED, T0)
                .transitionTo(PublicationStatus.APPROVED, T0);
        publications.save(publication);
        return id;
    }

    UUID createReelPublication(String caption, boolean aiGenerated, UUID videoId, UUID coverId) {
        return createReelPublication(caption, aiGenerated, videoId, coverId, T0);
    }

    UUID createReelPublication(String caption, boolean aiGenerated, UUID videoId, UUID coverId, Instant due) {
        List<PublicationItemMedia> attachments = new ArrayList<>();
        attachments.add(new PublicationItemMedia(videoId, 0, MediaRole.PRIMARY));
        if (coverId != null) {
            attachments.add(new PublicationItemMedia(coverId, 1, MediaRole.THUMBNAIL));
        }
        UUID id = UUID.randomUUID();
        PublicationItem item = new PublicationItem(UUID.randomUUID(), 0, null, caption, attachments);
        Publication publication = Publication.draft(id, Owners.admin(), null, accountId, PublicationFormat.INSTAGRAM_REEL,
                aiGenerated, List.of(item), due)
                .scheduledFor(due, due)
                .transitionTo(PublicationStatus.SCHEDULED, due)
                .transitionTo(PublicationStatus.APPROVED, due);
        publications.save(publication);
        return id;
    }

    long manualTaskCount(UUID publicationId) {
        return QuarkusTransaction.requiringNew().call(() -> ((Number) entityManager
                .createNativeQuery("select count(*) from manual_task where publication_id = :publicationId")
                .setParameter("publicationId", publicationId).getSingleResult()).longValue());
    }

    void stubQuota(int used, int total) {
        wiremock.register(get(urlPathEqualTo(QUOTA_PATH))
                .willReturn(json("{\"data\":[{\"quota_usage\":" + used
                        + ",\"config\":{\"quota_total\":" + total + ",\"quota_duration\":86400}}]}")));
    }

    void stubSuccessfulCarousel(UUID publicationId, List<UUID> assets, List<String> childIds, boolean aiGenerated,
            String carouselId, String mediaId, String permalink) {
        for (int i = 0; i < assets.size(); i++) {
            stubChildCreate(assets.get(i), publicationId, childIds.get(i));
            stubChildStatus(childIds.get(i), "FINISHED");
        }
        stubCarouselCreate(childIds, aiGenerated, carouselId);
        stubChildStatus(carouselId, "FINISHED");
        stubRecentMediaEmpty();
        stubPublish(carouselId, mediaId);
        stubPermalink(mediaId, permalink);
    }

    /**
     * Meta takes {@code is_ai_generated} on the carousel container only and answers a slide that carries it like this.
     */
    private void stubRefusalOfAnAiLabelOnASlide() {
        wiremock.register(post(urlPathEqualTo(MEDIA_PATH))
                .withRequestBody(containing("is_carousel_item=true"))
                .withRequestBody(containing("is_ai_generated"))
                .atPriority(1)
                .willReturn(aResponse().withStatus(400).withHeader("Content-Type", "application/json")
                        .withBody("{\"error\":{\"message\":\"Invalid parameter\",\"code\":100,"
                                + "\"error_subcode\":2207100}}")));
    }

    void stubChildCreate(UUID assetId, UUID publicationId, String childId) {
        wiremock.register(post(urlPathEqualTo(MEDIA_PATH))
                .withRequestBody(containing("is_carousel_item=true"))
                .withRequestBody(containing("image_url="))
                .withRequestBody(containing(uploadedFilenames.get(assetId)))
                .willReturn(json("{\"id\":\"" + childId + "\"}")));
    }

    String uploadedFilename(UUID assetId) {
        return uploadedFilenames.get(assetId);
    }

    void stubCarouselCreate(List<String> childIds, boolean aiGenerated, String carouselId) {
        var request = post(urlPathEqualTo(MEDIA_PATH))
                .withRequestBody(containing("media_type=CAROUSEL"))
                .withRequestBody(containing("children=" + encoded(String.join(",", childIds))));
        if (aiGenerated) {
            request = request.withRequestBody(containing("is_ai_generated=true"));
        }
        wiremock.register(request.willReturn(json("{\"id\":\"" + carouselId + "\"}")));
    }

    void stubSingleImageCreate(UUID assetId, UUID publicationId, String caption, boolean aiGenerated,
            String containerId) {
        var request = post(urlPathEqualTo(MEDIA_PATH))
                .withRequestBody(containing("image_url=" + encoded(issueUrl(assetId, publicationId))))
                .withRequestBody(containing("caption=" + encoded(caption)));
        if (aiGenerated) {
            request = request.withRequestBody(containing("is_ai_generated=true"));
        }
        wiremock.register(request.willReturn(json("{\"id\":\"" + containerId + "\"}")));
    }

    void stubChildStatus(String containerId, String status) {
        wiremock.register(get(urlPathEqualTo(VERSION + "/" + containerId))
                .withQueryParam("fields", equalTo("status_code,status"))
                .willReturn(json("{\"status_code\":\"" + status + "\"}")));
    }

    void stubChildStatusSequence(String containerId, List<String> statuses) {
        String scenario = "container-status-" + containerId;
        String state = Scenario.STARTED;
        for (int i = 0; i < statuses.size(); i++) {
            String nextState = "poll-" + (i + 1);
            var request = get(urlPathEqualTo(VERSION + "/" + containerId))
                    .withQueryParam("fields", equalTo("status_code,status"))
                    .inScenario(scenario)
                    .whenScenarioStateIs(state)
                    .atPriority(1);
            if (i < statuses.size() - 1) {
                request = request.willSetStateTo(nextState);
            }
            wiremock.register(request.willReturn(json("{\"status_code\":\"" + statuses.get(i) + "\"}")));
            state = nextState;
        }
    }

    void stubRecentMediaEmpty() {
        wiremock.register(get(urlPathEqualTo(VERSION + "/" + IG_USER_ID + "/media"))
                .willReturn(json("{\"data\":[]}")));
    }

    void stubPublish(String containerId, String mediaId) {
        wiremock.register(post(urlPathEqualTo(PUBLISH_PATH))
                .withRequestBody(containing("creation_id=" + encoded(containerId)))
                .willReturn(json("{\"id\":\"" + mediaId + "\"}")));
    }

    void stubPermalink(String mediaId, String permalink) {
        wiremock.register(get(urlPathEqualTo(VERSION + "/" + mediaId))
                .withQueryParam("fields", equalTo("permalink"))
                .willReturn(json("{\"permalink\":\"" + permalink + "\"}")));
    }

    List<LoggedRequest> childRequests() {
        return wiremock.findAll(postRequestedFor(urlPathEqualTo(MEDIA_PATH))
                .withRequestBody(containing("is_carousel_item=true")));
    }

    String issueUrl(UUID assetId, UUID publicationId) {
        return publicMediaLinks.issue(Owners.admin(), assetId, publicationId, Duration.ofHours(25),
                MediaVariantService.INSTAGRAM_JPEG_VARIANT).url().toString();
    }

    static String formValue(LoggedRequest request, String name) {
        for (String part : request.getBodyAsString().split("&")) {
            int separator = part.indexOf('=');
            if (separator > 0 && name.equals(URLDecoder.decode(part.substring(0, separator),
                    StandardCharsets.UTF_8))) {
                return URLDecoder.decode(part.substring(separator + 1), StandardCharsets.UTF_8);
            }
        }
        return null;
    }

    static String encoded(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private static ResponseDefinitionBuilder json(String body) {
        return aResponse().withStatus(200).withHeader("Content-Type", "application/json").withBody(body);
    }
}
