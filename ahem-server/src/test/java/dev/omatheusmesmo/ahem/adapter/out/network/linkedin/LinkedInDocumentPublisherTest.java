package dev.omatheusmesmo.ahem.adapter.out.network.linkedin;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.containing;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.put;
import static com.github.tomakehurst.wiremock.client.WireMock.putRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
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
@TestProfile(LinkedInDocumentPublisherTest.LinkedInPublisherProfile.class)
class LinkedInDocumentPublisherTest {

    private static final Instant T0 = Instant.parse("2026-12-17T10:00:00Z");
    private static final String ACCESS = "linkedin-access-token";
    private static final String PERSON_URN = "urn:li:person:test-subject";
    private static final String DOCUMENT_URN = "urn:li:document:doc-1";
    private static final String UPLOAD_URL = "https://api.linkedin.com/upload/doc-1";
    private static final String POST_URN = "urn:li:share:12345";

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
        clock.fix(T0);
        accountId = seedAccount();
        stubInitializeUpload();
        stubBinaryUpload();
        stubCreatePost(201, POST_URN);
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
    void documentPostRunsInitializeUploadPutAndCreateWithVersionHeaders() {
        UUID pubId = insertDocumentPost("Hello (world) _underscore_", "Carousel title");

        assertEquals(1, dispatcher.dispatchDue("linkedin-test"));

        wiremock.verify(1, postRequestedFor(urlPathEqualTo("/rest/documents"))
                .withQueryParam("action", equalTo("initializeUpload"))
                .withHeader("LinkedIn-Version", equalTo("202611"))
                .withHeader("X-Restli-Protocol-Version", equalTo("2.0.0")));
        wiremock.verify(1, putRequestedFor(urlPathEqualTo("/upload/doc-1")));
        wiremock.verify(1, postRequestedFor(urlPathEqualTo("/rest/posts"))
                .withRequestBody(matchingJsonPath("$.content.media.id", equalTo(DOCUMENT_URN)))
                .withRequestBody(matchingJsonPath("$.content.media.title", equalTo("Carousel title")))
                .withRequestBody(matchingJsonPath("$.commentary", containing("\\(world\\)")))
                .withRequestBody(matchingJsonPath("$.author", equalTo(PERSON_URN))));

        Publication published = publications.findByIdAcrossOwners(pubId).orElseThrow();
        assertEquals(PublicationStatus.PUBLISHED, published.status());
        assertEquals(POST_URN, published.externalId());
        assertTrue(published.permalink().contains(POST_URN));
    }

    @Test
    void resumeAfterUploadDoesNotInitializeSecondDocument() {
        UUID pubId = insertDocumentPost("Text", "Title");
        beginPublishingWithSteps(pubId, List.of(
                PublicationStep.pending(UUID.randomUUID(), pubId, 0, "init-doc", T0)
                        .markDone(DOCUMENT_URN, UPLOAD_URL, T0),
                PublicationStep.pending(UUID.randomUUID(), pubId, 1, "upload-doc", T0)
                        .markDone(DOCUMENT_URN, null, T0),
                PublicationStep.pending(UUID.randomUUID(), pubId, 2, "create-post", T0)));

        stubCreatePost(201, POST_URN);

        assertEquals(1, dispatcher.dispatchDue("linkedin-test"));

        wiremock.verify(0, postRequestedFor(urlPathEqualTo("/rest/documents")));
        wiremock.verify(0, putRequestedFor(urlPathEqualTo("/upload/doc-1")));
        wiremock.verify(1, postRequestedFor(urlPathEqualTo("/rest/posts")));
    }

    @Test
    void unauthorizedCreatePostNeedsReauth() {
        UUID pubId = insertDocumentPost("Text", "Title");
        markStepsDoneThroughUpload(pubId);
        wiremock.register(post(urlPathEqualTo("/rest/posts"))
                .willReturn(aResponse().withStatus(401).withHeader("Content-Type", "application/json")
                        .withBody("{\"message\":\"Unauthorized\"}")));

        assertEquals(1, dispatcher.dispatchDue("linkedin-test"));

        Publication publication = publications.findByIdAcrossOwners(pubId).orElseThrow();
        assertEquals(PublicationStatus.NEEDS_ATTENTION, publication.status());
    }

    @Test
    void rateLimitedCreatePostIsRetryable() {
        UUID pubId = insertDocumentPost("Text", "Title");
        markStepsDoneThroughUpload(pubId);
        wiremock.register(post(urlPathEqualTo("/rest/posts"))
                .willReturn(aResponse().withStatus(429).withHeader("Retry-After", "120")
                        .withBody("{\"message\":\"Rate limited\"}")));

        assertEquals(1, dispatcher.dispatchDue("linkedin-test"));

        PublicationStep postStep = steps.findByPublication(Owners.admin(), pubId).stream()
                .filter(step -> LinkedInStepAction.CREATE_POST.equals(step.action()))
                .findFirst()
                .orElseThrow();
        assertEquals(PublicationStepStatus.WAITING, postStep.status());
        assertTrue(postStep.lastError().contains("Rate limited"));
    }

    @Test
    void validationErrorIsFatal() {
        UUID pubId = insertDocumentPost("Text", "Title");
        markStepsDoneThroughUpload(pubId);
        wiremock.register(post(urlPathEqualTo("/rest/posts"))
                .willReturn(aResponse().withStatus(422).withHeader("Content-Type", "application/json")
                        .withBody("{\"message\":\"Invalid commentary\"}")));

        assertEquals(1, dispatcher.dispatchDue("linkedin-test"));

        Publication publication = publications.findByIdAcrossOwners(pubId).orElseThrow();
        assertEquals(PublicationStatus.FAILED, publication.status());
    }

    private void markStepsDoneThroughUpload(UUID pubId) {
        beginPublishingWithSteps(pubId, List.of(
                PublicationStep.pending(UUID.randomUUID(), pubId, 0, "init-doc", T0)
                        .markDone(DOCUMENT_URN, UPLOAD_URL, T0),
                PublicationStep.pending(UUID.randomUUID(), pubId, 1, "upload-doc", T0)
                        .markDone(DOCUMENT_URN, null, T0),
                PublicationStep.pending(UUID.randomUUID(), pubId, 2, "create-post", T0)));
    }

    private void beginPublishingWithSteps(UUID pubId, List<PublicationStep> planned) {
        Publication pub = publications.findByIdAcrossOwners(pubId).orElseThrow();
        if (pub.status() == PublicationStatus.APPROVED) {
            pub = pub.transitionTo(PublicationStatus.PUBLISHING, T0);
            publications.save(pub);
        }
        for (PublicationStep step : planned) {
            steps.save(step);
        }
    }

    private UUID insertDocumentPost(String text, String title) {
        UUID pdfId = uploadPdf();
        UUID pubId = UUID.randomUUID();
        PublicationItem item = new PublicationItem(
                UUID.randomUUID(),
                0,
                title,
                text,
                List.of(new PublicationItemMedia(pdfId, 0, MediaRole.PRIMARY)));
        Publication draft = Publication.draft(pubId, Owners.admin(), null, accountId, PublicationFormat.LINKEDIN_DOCUMENT,
                false,
                List.of(item), T0);
        draft = draft.scheduledFor(T0, T0);
        draft = draft.transitionTo(PublicationStatus.SCHEDULED, T0).transitionTo(PublicationStatus.APPROVED, T0);
        publications.save(draft);
        return pubId;
    }

    private UUID uploadPdf() {
        byte[] bytes = MediaFixtures.pdf();
        return mediaService.upload(Owners.admin(), new ByteArrayInputStream(bytes), "carousel.pdf").asset().id();
    }

    private UUID seedAccount() {
        UUID id = UUID.randomUUID();
        accounts.save(
                new SocialAccount(id, Owners.admin(), Network.LINKEDIN, PERSON_URN, "Matheus", "Matheus", AccountStatus.ACTIVE,
                        T0, T0));
        vault.store(id, CredentialKind.ACCESS_TOKEN, Secret.of(ACCESS), T0.plus(Duration.ofDays(55)));
        return id;
    }

    private void stubInitializeUpload() {
        wiremock.register(post(urlPathEqualTo("/rest/documents"))
                .withQueryParam("action", equalTo("initializeUpload"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"value":{"uploadUrl":"%s","document":"%s"}}
                                """.formatted(UPLOAD_URL, DOCUMENT_URN))));
    }

    private void stubBinaryUpload() {
        wiremock.register(put(urlPathEqualTo("/upload/doc-1"))
                .willReturn(aResponse().withStatus(200)));
    }

    private void stubCreatePost(int status, String postUrn) {
        wiremock.register(post(urlPathEqualTo("/rest/posts"))
                .willReturn(aResponse().withStatus(status).withHeader("x-restli-id", postUrn)));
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

    public static final class LinkedInPublisherProfile implements QuarkusTestProfile {

        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of(
                    "quarkus.arc.exclude-types",
                    "dev.omatheusmesmo.ahem.support.FakeLinkedInPublisher,dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramOAuthProvider,dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramAccountHealthEnricher",
                    "ahem.networks.linkedin.enabled", "true",
                    "ahem.networks.linkedin.client-id", "fake-li-client",
                    "ahem.networks.linkedin.client-secret", "fake-li-secret");
        }
    }
}
