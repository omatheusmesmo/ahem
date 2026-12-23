package dev.omatheusmesmo.ahem.adapter.out.network.youtube;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.containing;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.put;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.ByteArrayInputStream;
import java.io.IOException;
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
@ConnectWireMock(restClient = "google-oauth")
@ConnectWireMock(restClient = "youtube-api")
@TestProfile(YouTubeUploadAheadTest.UploadAheadProfile.class)
class YouTubeUploadAheadTest {

    private static final Instant T0 = Instant.parse("2026-12-17T18:00:00Z");
    private static final String SESSION_PATH = "/upload/youtube/v3/resumable-ahead";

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
    MutableClock clock;

    @Inject
    EntityManager entityManager;

    private UUID accountId;

    @BeforeEach
    void setUp() {
        wiremock.resetMappings();
        wiremock.resetRequests();
        clock.fix(T0);
        accountId = UUID.randomUUID();
        accounts.save(new SocialAccount(accountId, Owners.admin(), Network.YOUTUBE, "UC_ahead_" + accountId, "@ahead", "Ahead",
                AccountStatus.ACTIVE, T0, T0));
        vault.store(accountId, CredentialKind.ACCESS_TOKEN, Secret.of("yt-ahead-access"), T0.plus(Duration.ofHours(1)));
    }

    @AfterEach
    void tearDown() {
        clock.reset();
        if (accountId != null) {
            UUID id = accountId;
            QuarkusTransaction.requiringNew().run(() -> {
                entityManager.createNativeQuery("delete from publication where account_id = :id")
                        .setParameter("id", id).executeUpdate();
                entityManager.createNativeQuery("delete from youtube_quota_usage where account_id = :id")
                        .setParameter("id", id).executeUpdate();
                entityManager.createNativeQuery("delete from credential where account_id = :id")
                        .setParameter("id", id).executeUpdate();
                entityManager.createNativeQuery("delete from social_account where id = :id")
                        .setParameter("id", id).executeUpdate();
            });
            accountId = null;
        }
    }

    @Test
    void uploadAheadSendsPrivateWithPublishAt() throws IOException {
        UUID videoId = mediaService.upload(Owners.admin(),
                new ByteArrayInputStream(MediaFixtures.mp4Header(1080, 1920, 1000, 15_000)), "ahead.mp4")
                .asset().id();
        wiremock.register(post(urlPathEqualTo("/upload/youtube/v3/videos"))
                .willReturn(aResponse().withStatus(200)
                        .withHeader("Location", "https://youtube.googleapis.com" + SESSION_PATH)));
        wiremock.register(put(urlPathEqualTo(SESSION_PATH))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("{\"id\":\"ahead-vid-1\"}")));
        wiremock.register(get(urlPathEqualTo("/youtube/v3/videos"))
                .withQueryParam("id", equalTo("ahead-vid-1"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("{\"items\":[{\"id\":\"ahead-vid-1\",\"status\":{\"uploadStatus\":\"processed\","
                                + "\"privacyStatus\":\"private\"},\"processingDetails\":{\"processingStatus\":\"succeeded\"}}]}")));

        UUID pubId = UUID.randomUUID();
        PublicationItem item = new PublicationItem(UUID.randomUUID(), 0, "Ahead Short", "Desc",
                List.of(new PublicationItemMedia(videoId, 0, MediaRole.PRIMARY)));
        Publication draft = Publication.draft(pubId, Owners.admin(), null, accountId, PublicationFormat.YOUTUBE_SHORT, false,
                List.of(item), T0)
                .withMadeForKids(false, T0)
                .scheduledFor(T0, T0)
                .transitionTo(PublicationStatus.SCHEDULED, T0)
                .transitionTo(PublicationStatus.APPROVED, T0);
        publications.save(draft);

        assertEquals(1, dispatcher.dispatchDue("yt-ahead"));
        wiremock.verify(1, postRequestedFor(urlPathEqualTo("/upload/youtube/v3/videos"))
                .withRequestBody(containing("\"privacyStatus\":\"private\""))
                .withRequestBody(containing("\"publishAt\":\"" + T0 + "\"")));
        assertEquals(PublicationStatus.PUBLISHED, publications.findByIdAcrossOwners(pubId).orElseThrow().status());
    }

    public static final class UploadAheadProfile implements QuarkusTestProfile {

        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of(
                    "quarkus.arc.exclude-types",
                    "dev.omatheusmesmo.ahem.adapter.out.network.x.XOAuthProvider,dev.omatheusmesmo.ahem.adapter.out.network.x.XPublisher,dev.omatheusmesmo.ahem.adapter.out.network.linkedin.LinkedInOAuthProvider,dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramOAuthProvider,dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramAccountHealthEnricher,dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramCarouselPublisher",
                    "ahem.networks.youtube.enabled", "true",
                    "ahem.networks.youtube.client-id", "fake-google-client",
                    "ahem.networks.youtube.client-secret", "fake-google-secret",
                    "ahem.networks.youtube.upload-ahead", "true");
        }
    }
}
