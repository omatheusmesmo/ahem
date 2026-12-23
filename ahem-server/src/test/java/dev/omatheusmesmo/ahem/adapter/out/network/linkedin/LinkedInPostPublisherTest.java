package dev.omatheusmesmo.ahem.adapter.out.network.linkedin;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.binaryEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.put;
import static com.github.tomakehurst.wiremock.client.WireMock.putRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder;
import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.stubbing.Scenario;

import dev.omatheusmesmo.ahem.application.content.PublicationValidator;
import dev.omatheusmesmo.ahem.application.media.MediaService;
import dev.omatheusmesmo.ahem.application.port.CredentialVault;
import dev.omatheusmesmo.ahem.application.port.MediaAssetRepository;
import dev.omatheusmesmo.ahem.application.port.PublicationRepository;
import dev.omatheusmesmo.ahem.application.port.PublicationStepRepository;
import dev.omatheusmesmo.ahem.application.port.SocialAccountRepository;
import dev.omatheusmesmo.ahem.application.publishing.NetworkResilience;
import dev.omatheusmesmo.ahem.application.publishing.PublicationDispatcher;
import dev.omatheusmesmo.ahem.application.tenancy.AcrossOwners;
import dev.omatheusmesmo.ahem.domain.AccountStatus;
import dev.omatheusmesmo.ahem.domain.CredentialKind;
import dev.omatheusmesmo.ahem.domain.DomainException;
import dev.omatheusmesmo.ahem.domain.MediaAsset;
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
import io.quarkus.test.junit.TestProfile;

@AcrossOwners
@QuarkusTest
@QuarkusTestResource(OAuthTestResource.class)
@ConnectWireMock(restClient = "linkedin-api")
@ConnectWireMock(restClient = "linkedin-upload")
@TestProfile(LinkedInDocumentPublisherTest.LinkedInPublisherProfile.class)
class LinkedInPostPublisherTest {

    private static final Instant T0 = Instant.parse("2026-12-17T10:00:00Z");
    private static final String ACCESS = "linkedin-access-token";
    private static final String PERSON_URN_PREFIX = "urn:li:person:post-";
    private static final String POST_URN = "urn:li:share:24680";
    private static final String EARLIER_URN = "urn:li:share:7519840543112097792";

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
    MediaAssetRepository mediaAssets;

    @Inject
    PublicationValidator validator;

    @Inject
    NetworkResilience resilience;

    @Inject
    MutableClock clock;

    @Inject
    EntityManager entityManager;

    private final List<UUID> syntheticAssets = new ArrayList<>();
    private String personUrn;
    private UUID accountId;

    @BeforeEach
    void setUp() {
        wiremock.resetMappings();
        wiremock.resetRequests();
        resilience.resetCircuitBreaker(Network.LINKEDIN);
        clock.fix(T0);
        personUrn = PERSON_URN_PREFIX + UUID.randomUUID();
        accountId = seedAccount();
        stubCreatePost();
    }

    @AfterEach
    void tearDown() {
        clock.reset();
        resilience.resetCircuitBreaker(Network.LINKEDIN);
        syntheticAssets.forEach(id -> mediaAssets.deleteById(Owners.admin(), id));
        syntheticAssets.clear();
        deleteAccountData(accountId);
    }

    @Test
    void textOnlyPostCreatesOnePostWithoutContent() {
        UUID pubId = insertPost("Text (only) post " + UUID.randomUUID(), null, List.of());

        assertEquals(1, dispatcher.dispatchDue("linkedin-test"));

        Publication published = publication(pubId);
        assertEquals(PublicationStatus.PUBLISHED, published.status(), published.failureReason());
        assertEquals(POST_URN, published.externalId());
        assertEquals("https://www.linkedin.com/feed/update/" + POST_URN, published.permalink());
        wiremock.verify(0, postRequestedFor(urlPathEqualTo("/rest/images")));
        wiremock.verify(1, postRequestedFor(urlPathEqualTo("/rest/posts"))
                .withHeader("Authorization", equalTo("Bearer " + ACCESS))
                .withHeader("LinkedIn-Version", equalTo("202611"))
                .withHeader("X-Restli-Protocol-Version", equalTo("2.0.0"))
                .withRequestBody(matchingJsonPath("$.author", equalTo(personUrn)))
                .withRequestBody(matchingJsonPath("$.lifecycleState", equalTo("PUBLISHED"))));
        String body = postBody();
        assertTrue(body.contains("Text \\\\(only\\\\) post"), body);
        assertFalse(body.contains("\"content\""), body);
    }

    @Test
    void oneImageIsUploadedAndReferencedAsMedia() {
        byte[] bytes = png();
        UUID asset = upload(bytes);
        stubImages("img-1");
        UUID pubId = insertPost("One image", null, List.of(media(asset, 0, "A honey square")));

        assertEquals(1, dispatcher.dispatchDue("linkedin-test"));

        Publication published = publication(pubId);
        assertEquals(PublicationStatus.PUBLISHED, published.status(), published.failureReason());
        assertEquals("A honey square", published.items().getFirst().media().getFirst().altText());
        wiremock.verify(1, postRequestedFor(urlPathEqualTo("/rest/images"))
                .withQueryParam("action", equalTo("initializeUpload"))
                .withHeader("LinkedIn-Version", equalTo("202611"))
                .withHeader("X-Restli-Protocol-Version", equalTo("2.0.0"))
                .withRequestBody(matchingJsonPath("$.initializeUploadRequest.owner", equalTo(personUrn))));
        wiremock.verify(1, putRequestedFor(urlPathEqualTo("/upload/img-1"))
                .withHeader("Authorization", equalTo("Bearer " + ACCESS))
                .withRequestBody(binaryEqualTo(bytes)));
        wiremock.verify(1, postRequestedFor(urlPathEqualTo("/rest/posts"))
                .withRequestBody(matchingJsonPath("$.content.media.id", equalTo(imageUrn("img-1"))))
                .withRequestBody(matchingJsonPath("$.content.media.altText", equalTo("A honey square"))));
        String body = postBody();
        assertFalse(body.contains("\"title\""), body);
        assertFalse(body.contains("multiImage"), body);
    }

    @Test
    void altTextOfTheItemDescribesASingleImage() {
        stubImages("img-1");
        UUID pubId = insertPost("One image", "Alt on the item", List.of(media(upload(png()), 0, null)));

        assertEquals(1, dispatcher.dispatchDue("linkedin-test"));

        assertEquals(PublicationStatus.PUBLISHED, publication(pubId).status());
        wiremock.verify(1, postRequestedFor(urlPathEqualTo("/rest/posts"))
                .withRequestBody(matchingJsonPath("$.content.media.altText", equalTo("Alt on the item"))));
    }

    @Test
    void severalImagesKeepTheirOrderAndAltTextInAMultiImagePost() {
        stubImages("img-1", "img-2", "img-3");
        UUID pubId = insertPost("Three images", null, List.of(
                media(upload(png()), 0, "first"),
                media(upload(png()), 1, "second"),
                media(upload(png()), 2, null)));

        assertEquals(1, dispatcher.dispatchDue("linkedin-test"));

        Publication published = publication(pubId);
        assertEquals(PublicationStatus.PUBLISHED, published.status(), published.failureReason());
        assertEquals(List.of("upload-image:0", "upload-image:1", "upload-image:2", "create-post"),
                steps.findByPublication(Owners.admin(), pubId).stream().map(PublicationStep::action).toList());
        wiremock.verify(3, putRequestedFor(urlPathMatching("/upload/img-.*")));
        wiremock.verify(1, postRequestedFor(urlPathEqualTo("/rest/posts"))
                .withRequestBody(matchingJsonPath("$.content.multiImage.images[0].id", equalTo(imageUrn("img-1"))))
                .withRequestBody(matchingJsonPath("$.content.multiImage.images[1].id", equalTo(imageUrn("img-2"))))
                .withRequestBody(matchingJsonPath("$.content.multiImage.images[2].id", equalTo(imageUrn("img-3"))))
                .withRequestBody(matchingJsonPath("$.content.multiImage.images[0].altText", equalTo("first")))
                .withRequestBody(matchingJsonPath("$.content.multiImage.images[1].altText", equalTo("second"))));
        String body = postBody();
        assertEquals(2, body.split("\"altText\"", -1).length - 1, body);
        assertFalse(body.contains("\"media\""), body);
    }

    @Test
    void failedImageUploadIsRetriedWithoutCreatingThePost() {
        stubImages("img-1");
        wiremock.register(put(urlPathEqualTo("/upload/img-1")).willReturn(aResponse().withStatus(503)));
        UUID pubId = insertPost("Retry upload", null, List.of(media(upload(png()), 0, null)));

        assertEquals(1, dispatcher.dispatchDue("linkedin-test"));

        assertEquals(PublicationStatus.PUBLISHING, publication(pubId).status());
        assertEquals(PublicationStepStatus.WAITING, step(pubId, "upload-image:0").status());
        wiremock.verify(0, postRequestedFor(urlPathEqualTo("/rest/posts")));
    }

    @Test
    void rateLimitedPostHonoursRetryAfter() {
        stubPostRefusal(429, "Rate limited", "120");
        UUID pubId = insertPost("Rate limit " + UUID.randomUUID(), null, List.of());

        assertEquals(1, dispatcher.dispatchDue("linkedin-test"));

        PublicationStep create = step(pubId, "create-post");
        assertEquals(PublicationStepStatus.WAITING, create.status());
        assertFalse(create.nextAttemptAt().isBefore(T0.plusSeconds(120)));
        assertTrue(create.lastError().contains("Rate limited"), create.lastError());
    }

    @Test
    void policyAndPermissionRefusalsAreNeverRetried() {
        stubPostRefusal(403, "Not enough permissions to access: partnerApiPosts.CREATE", null);
        UUID denied = insertPost("Denied " + UUID.randomUUID(), null, List.of());
        assertEquals(1, dispatcher.dispatchDue("linkedin-test"));
        stubPostRefusal(422, "Content violates our policies", null);
        UUID policy = insertPost("Policy " + UUID.randomUUID(), null, List.of());
        assertEquals(1, dispatcher.dispatchDue("linkedin-test"));

        clock.advance(Duration.ofHours(2));
        dispatcher.dispatchDue("linkedin-test");

        assertEquals(PublicationStatus.FAILED, publication(denied).status());
        assertTrue(publication(denied).failureReason().contains("Not enough permissions"),
                publication(denied).failureReason());
        assertTrue(publication(denied).failureReason().contains("w_member_social"));
        assertEquals(PublicationStatus.FAILED, publication(policy).status());
        assertTrue(publication(policy).failureReason().contains("Content violates our policies"));
        wiremock.verify(2, postRequestedFor(urlPathEqualTo("/rest/posts")));
    }

    @Test
    void duplicateRefusalOfAFirstAttemptFailsThePublication() {
        stubDuplicate();
        UUID pubId = insertPost("Duplicate " + UUID.randomUUID(), null, List.of());

        assertEquals(1, dispatcher.dispatchDue("linkedin-test"));

        Publication failed = publication(pubId);
        assertEquals(PublicationStatus.FAILED, failed.status());
        assertTrue(failed.failureReason().contains(EARLIER_URN), failed.failureReason());
    }

    @Test
    void interruptedPostCreationAdoptsThePostNamedByTheDuplicateRefusal() {
        stubDuplicate();
        UUID pubId = insertPost("Interrupted " + UUID.randomUUID(), null, List.of(media(upload(png()), 0, null)));
        beginPublishing(pubId, List.of(
                PublicationStep.pending(UUID.randomUUID(), pubId, 0, "upload-image:0", T0)
                        .markDone(imageUrn("done"), null, T0),
                PublicationStep.pending(UUID.randomUUID(), pubId, 1, "create-post", T0).markInProgress(T0)));

        assertEquals(1, dispatcher.dispatchDue("linkedin-test"));

        Publication published = publication(pubId);
        assertEquals(PublicationStatus.PUBLISHED, published.status(), published.failureReason());
        assertEquals(EARLIER_URN, published.externalId());
        wiremock.verify(0, postRequestedFor(urlPathEqualTo("/rest/images")));
        wiremock.verify(1, postRequestedFor(urlPathEqualTo("/rest/posts"))
                .withRequestBody(matchingJsonPath("$.content.media.id", equalTo(imageUrn("done")))));
    }

    @Test
    void retriedPostCreationAdoptsThePostAnEarlierAttemptCreated() {
        stubPostRefusal(503, "Service unavailable", null);
        UUID pubId = insertPost("Retried " + UUID.randomUUID(), null, List.of());
        assertEquals(1, dispatcher.dispatchDue("linkedin-test"));
        assertEquals(PublicationStatus.PUBLISHING, publication(pubId).status());

        stubDuplicate();
        clock.advance(Duration.ofHours(2));
        assertEquals(1, dispatcher.dispatchDue("linkedin-test"));

        assertEquals(PublicationStatus.PUBLISHED, publication(pubId).status(), publication(pubId).failureReason());
        assertEquals(EARLIER_URN, publication(pubId).externalId());
    }

    @Test
    void refusedImageRegistrationCreatesNoPost() {
        wiremock.register(post(urlPathEqualTo("/rest/images"))
                .willReturn(json(400, "{\"message\":\"Image owner is not allowed\"}")));
        UUID pubId = insertPost("Refused image", null, List.of(media(upload(png()), 0, null)));

        assertEquals(1, dispatcher.dispatchDue("linkedin-test"));

        assertEquals(PublicationStatus.FAILED, publication(pubId).status());
        assertTrue(publication(pubId).failureReason().contains("Image owner is not allowed"));
        wiremock.verify(0, postRequestedFor(urlPathEqualTo("/rest/posts")));
    }

    @Test
    void textPostsCountAgainstTheLinkedInDailyCap() {
        for (int i = 0; i < 5; i++) {
            UUID within = insertPost("Cap " + i + " " + UUID.randomUUID(), null, List.of());
            assertEquals(1, dispatcher.dispatchDue("linkedin-test"));
            assertEquals(PublicationStatus.PUBLISHED, publication(within).status());
        }
        UUID over = insertPost("Cap over " + UUID.randomUUID(), null, List.of());

        dispatcher.dispatchDue("linkedin-test");

        assertEquals(PublicationStatus.NEEDS_ATTENTION, publication(over).status());
        assertTrue(publication(over).failureReason().contains("Daily publishing cap"));
        wiremock.verify(5, postRequestedFor(urlPathEqualTo("/rest/posts")));
    }

    @Test
    void validationAcceptsTheDocumentedLimits() {
        UUID largest = synthetic("image/jpeg", 6000, 6025, 5_000_000L);
        List<PublicationItemMedia> twenty = IntStream.range(0, 20)
                .mapToObj(position -> media(largest, position, "a".repeat(1000)))
                .toList();

        assertDoesNotThrow(() -> validate(item("a".repeat(3000), null, twenty)));
        assertDoesNotThrow(() -> validate(item("Text only", null, List.of())));
    }

    @Test
    void validationRefusesEachLimit() {
        UUID image = synthetic("image/png", 1200, 1200, 1024);
        List<PublicationItemMedia> one = List.of(media(image, 0, null));
        List<PublicationItemMedia> twentyOne = IntStream.range(0, 21)
                .mapToObj(position -> media(image, position, null))
                .toList();

        assertRefused("non-blank text", item(" ", null, one));
        assertRefused("3000 characters", item("a".repeat(3001), null, one));
        assertRefused("exceeds maximum 20", item("Text", null, twentyOne));
        assertRefused("not accepted",
                item("Text", null, List.of(media(synthetic("image/gif", 10, 10, 10), 0, null))));
        assertRefused("not accepted",
                item("Text", null, List.of(media(synthetic("application/pdf", 10, 10, 10), 0, null))));
        assertRefused("exceeds limit",
                item("Text", null, List.of(media(synthetic("image/png", 10, 10, 5_000_001L), 0, null))));
        assertRefused("fewer than 36152320 pixels",
                item("Text", null, List.of(media(synthetic("image/png", 6000, 6026, 10), 0, null))));
        assertRefused("without a thumbnail", item("Text", null, List.of(
                media(image, 0, null), new PublicationItemMedia(image, 1, MediaRole.THUMBNAIL))));
        assertRefused("exceeds 1000 characters", item("Text", null, List.of(media(image, 0, "a".repeat(1001)))));
        assertRefused("exceeds 1000 characters", item("Text", "a".repeat(1001), one));
        assertRefused("set altText on each media", item("Text", "Alt", List.of()));
        assertRefused("set altText on each media",
                item("Text", "Alt", List.of(media(image, 0, null), media(image, 1, null))));
        assertRefused("set altText on each media", item("Text", "Alt", List.of(media(image, 0, "Alt"))));
        DomainException twoItems = assertThrows(DomainException.class, () -> validator.validateContent(Owners.admin(),
                PublicationFormat.LINKEDIN_POST,
                List.of(item("One", null, List.of()),
                        new PublicationItem(UUID.randomUUID(), 1, null, "Two"))));
        assertTrue(twoItems.getMessage().contains("exactly one item"), twoItems.getMessage());
        DomainException otherFormat = assertThrows(DomainException.class, () -> validator.validateContent(Owners.admin(),
                PublicationFormat.INSTAGRAM_IMAGE,
                List.of(item("Caption", null, List.of(media(image, 0, "Alt"))))));
        assertTrue(otherFormat.getMessage().contains("only supported for LINKEDIN_POST"),
                otherFormat.getMessage());
    }

    private void validate(PublicationItem item) {
        validator.validateContent(Owners.admin(), PublicationFormat.LINKEDIN_POST, List.of(item));
    }

    private void assertRefused(String expected, PublicationItem item) {
        DomainException refusal = assertThrows(DomainException.class, () -> validate(item));
        assertTrue(refusal.getMessage().contains(expected), refusal.getMessage());
    }

    private static PublicationItem item(String text, String altText, List<PublicationItemMedia> media) {
        return new PublicationItem(UUID.randomUUID(), 0, null, text, media, altText);
    }

    private static PublicationItemMedia media(UUID asset, int position, String altText) {
        return new PublicationItemMedia(asset, position, MediaRole.PRIMARY, altText);
    }

    private UUID synthetic(String contentType, int width, int height, long sizeBytes) {
        UUID id = UUID.randomUUID();
        String sha256 = (id.toString() + UUID.randomUUID()).replace("-", "");
        mediaAssets.save(new MediaAsset(id, Owners.admin(), sha256, "synthetic", contentType, sizeBytes, width, height, null,
                "synthetic/" + sha256, T0));
        syntheticAssets.add(id);
        return id;
    }

    private static byte[] png() {
        return MediaFixtures.png(64, 64, UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8));
    }

    private UUID upload(byte[] bytes) {
        return mediaService.upload(Owners.admin(), new ByteArrayInputStream(bytes), "post.png").asset().id();
    }

    private UUID insertPost(String text, String altText, List<PublicationItemMedia> media) {
        UUID pubId = UUID.randomUUID();
        Publication approved = Publication
                .draft(pubId, Owners.admin(), null, accountId, PublicationFormat.LINKEDIN_POST, false,
                        List.of(item(text, altText, media)), T0)
                .scheduledFor(T0, T0)
                .transitionTo(PublicationStatus.SCHEDULED, T0)
                .transitionTo(PublicationStatus.APPROVED, T0);
        publications.save(approved);
        return pubId;
    }

    private void beginPublishing(UUID pubId, List<PublicationStep> planned) {
        publications.save(publication(pubId).transitionTo(PublicationStatus.PUBLISHING, T0));
        planned.forEach(steps::save);
    }

    private Publication publication(UUID pubId) {
        return publications.findByIdAcrossOwners(pubId).orElseThrow();
    }

    private PublicationStep step(UUID pubId, String action) {
        return steps.findByPublication(Owners.admin(), pubId).stream()
                .filter(step -> action.equals(step.action()))
                .findFirst()
                .orElseThrow();
    }

    private String postBody() {
        return wiremock.findAll(postRequestedFor(urlPathEqualTo("/rest/posts"))).getFirst().getBodyAsString();
    }

    private static String imageUrn(String name) {
        return "urn:li:image:" + name;
    }

    private void stubImages(String... names) {
        String state = Scenario.STARTED;
        for (int i = 0; i < names.length; i++) {
            var request = post(urlPathEqualTo("/rest/images"))
                    .withQueryParam("action", equalTo("initializeUpload"))
                    .inScenario("image-uploads")
                    .whenScenarioStateIs(state);
            if (i < names.length - 1) {
                state = "after-" + names[i];
                request = request.willSetStateTo(state);
            }
            wiremock.register(request.willReturn(json(200,
                    "{\"value\":{\"uploadUrl\":\"https://api.linkedin.com/upload/" + names[i]
                            + "\",\"image\":\"" + imageUrn(names[i]) + "\"}}")));
            wiremock.register(put(urlPathEqualTo("/upload/" + names[i])).willReturn(aResponse().withStatus(201)));
        }
    }

    private void stubCreatePost() {
        wiremock.register(post(urlPathEqualTo("/rest/posts"))
                .willReturn(aResponse().withStatus(201).withHeader("x-restli-id", POST_URN)));
    }

    private void stubPostRefusal(int status, String message, String retryAfter) {
        var response = json(status, "{\"message\":\"" + message + "\"}");
        if (retryAfter != null) {
            response = response.withHeader("Retry-After", retryAfter);
        }
        wiremock.register(post(urlPathEqualTo("/rest/posts")).willReturn(response));
    }

    private void stubDuplicate() {
        stubPostRefusal(422,
                "com.linkedin.content.common.exception.BadRequestResponseException: Content is a duplicate of "
                        + EARLIER_URN,
                null);
    }

    private static ResponseDefinitionBuilder json(int status, String body) {
        return aResponse().withStatus(status).withHeader("Content-Type", "application/json").withBody(body);
    }

    private UUID seedAccount() {
        UUID id = UUID.randomUUID();
        accounts.save(
                new SocialAccount(id, Owners.admin(), Network.LINKEDIN, personUrn, "Matheus", "Matheus", AccountStatus.ACTIVE,
                        T0, T0));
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
}
