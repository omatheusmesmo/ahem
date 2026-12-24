package dev.omatheusmesmo.ahem.adapter.out.network.youtube;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.containing;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.put;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.stream.Collectors;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.postgresql.Driver;

import com.github.tomakehurst.wiremock.client.WireMock;

import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.MediaFixtures;
import dev.omatheusmesmo.ahem.support.OAuthTestResource;
import dev.omatheusmesmo.ahem.support.SecurityTestResource;
import dev.omatheusmesmo.ahem.support.Versions;
import io.quarkiverse.wiremock.devservice.ConnectWireMock;
import io.quarkus.test.common.DevServicesContext;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusIntegrationTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import io.restassured.http.ContentType;

@QuarkusIntegrationTest
@QuarkusTestResource(OAuthTestResource.class)
@ConnectWireMock(restClient = "google-oauth")
@ConnectWireMock(restClient = "youtube-api")
@TestProfile(YouTubePublisherIT.PackagedProfile.class)
class YouTubePublisherIT {

    private static final String SESSION_PATH = "/upload/youtube/v3/resumable-it-1";

    WireMock wiremock;
    DevServicesContext devServices;

    private UUID accountId;
    private UUID mediaId;

    @BeforeEach
    void resetWireMock() {
        wiremock.resetMappings();
        wiremock.resetRequests();
    }

    @AfterEach
    void cleanDatabase() throws Exception {
        if (accountId != null) {
            try (Connection db = database()) {
                try (PreparedStatement deletePubs = db.prepareStatement("delete from publication where account_id = ?")) {
                    deletePubs.setObject(1, accountId);
                    deletePubs.executeUpdate();
                }
                try (PreparedStatement deleteQuota = db.prepareStatement(
                        "delete from youtube_quota_usage where account_id = ?")) {
                    deleteQuota.setObject(1, accountId);
                    deleteQuota.executeUpdate();
                }
                try (PreparedStatement deleteCreds = db.prepareStatement("delete from credential where account_id = ?")) {
                    deleteCreds.setObject(1, accountId);
                    deleteCreds.executeUpdate();
                }
                try (PreparedStatement deleteAcc = db.prepareStatement("delete from social_account where id = ?")) {
                    deleteAcc.setObject(1, accountId);
                    deleteAcc.executeUpdate();
                }
            }
        }
        if (mediaId != null) {
            ApiKeys.withKey(ApiKeys.secretWith("editor")).when().delete("/api/v1/media/" + mediaId);
        }
    }

    @Test
    void connectsUploadsShortAndRevokesOnDisconnectInPackagedApplication() throws Exception {
        String channelId = "UC_it_" + UUID.randomUUID();
        wiremock.register(post(urlPathEqualTo("/token"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("{\"access_token\":\"yt-it-access\",\"expires_in\":3600,"
                                + "\"refresh_token\":\"yt-it-refresh\"}")));
        wiremock.register(get(urlPathEqualTo("/youtube/v3/channels"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("{\"items\":[{\"id\":\"" + channelId
                                + "\",\"snippet\":{\"title\":\"IT Channel\",\"customUrl\":\"@itchannel\"}}]}")));
        wiremock.register(post(urlPathEqualTo("/upload/youtube/v3/videos"))
                .willReturn(aResponse().withStatus(200)
                        .withHeader("Location", "https://youtube.googleapis.com" + SESSION_PATH)));
        wiremock.register(put(urlPathEqualTo(SESSION_PATH))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("{\"id\":\"yt-it-vid\"}")));
        wiremock.register(get(urlPathEqualTo("/youtube/v3/videos"))
                .withQueryParam("id", equalTo("yt-it-vid"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("{\"items\":[{\"id\":\"yt-it-vid\",\"status\":{\"uploadStatus\":\"processed\","
                                + "\"privacyStatus\":\"public\"},\"processingDetails\":{\"processingStatus\":\"succeeded\"}}]}")));
        wiremock.register(post(urlPathEqualTo("/revoke"))
                .willReturn(aResponse().withStatus(200)));

        String authorizationUrl = ApiKeys.asAdmin()
                .when().post("/api/v1/accounts/connect/youtube")
                .then().statusCode(200)
                .extract().path("authorizationUrl");
        Map<String, String> query = parseQuery(URI.create(authorizationUrl));

        given()
                .queryParam("code", "yt-it-code")
                .queryParam("state", query.get("state"))
                .redirects().follow(false)
                .when().get("/oauth/callback/youtube")
                .then().statusCode(303);

        String accountIdRaw = ApiKeys.withKey(ApiKeys.secretWith("reader"))
                .queryParam("size", 100)
                .when().get("/api/v1/accounts")
                .then().statusCode(200)
                .extract().path("find { it.externalId == '" + channelId + "' }.id");
        accountId = UUID.fromString(accountIdRaw);

        mediaId = UUID.fromString(ApiKeys.withKey(ApiKeys.secretWith("editor"))
                .multiPart("file", "it-short.mp4", MediaFixtures.mp4Header(1080, 1920, 1000, 15_000), "video/mp4")
                .when().post("/api/v1/media")
                .then().statusCode(201)
                .extract().path("id"));

        UUID publicationId = UUID.fromString(ApiKeys.withKey(ApiKeys.secretWith("editor"))
                .contentType(ContentType.JSON)
                .body(Map.of(
                        "accountId", accountId,
                        "format", "YOUTUBE_SHORT",
                        "madeForKids", false,
                        "aiGenerated", true,
                        "items", List.of(Map.of(
                                "position", 0,
                                "title", "Native IT Short",
                                "text", "Uploaded by packaged app",
                                "media", List.of(Map.of(
                                        "mediaAssetId", mediaId,
                                        "position", 0,
                                        "role", "PRIMARY"))))))
                .when().post("/api/v1/publications")
                .then().statusCode(201)
                .extract().path("id"));

        ApiKeys.withKey(ApiKeys.secretWith("editor"))
                .contentType(ContentType.JSON)
                .body(Map.of("scheduledAt", Instant.now().plus(Duration.ofHours(1)).toString()))
                .when().post("/api/v1/publications/" + publicationId + "/schedule")
                .then().statusCode(200);
        ApiKeys.withKey(ApiKeys.secretWith("approver"))
                .when().post(Versions.approvePath(publicationId))
                .then().statusCode(200);
        makeDue(publicationId);

        String status = awaitStatus(publicationId);
        assertEquals("PUBLISHED", status);

        wiremock.verify(1, postRequestedFor(urlPathEqualTo("/upload/youtube/v3/videos"))
                .withRequestBody(containing("\"containsSyntheticMedia\":true"))
                .withRequestBody(containing("\"selfDeclaredMadeForKids\":false"))
                .withRequestBody(containing("\"hasPaidProductPlacement\":false")));

        try (Connection db = database();
                PreparedStatement deletePubs = db.prepareStatement("delete from publication where account_id = ?")) {
            deletePubs.setObject(1, accountId);
            deletePubs.executeUpdate();
        }
        ApiKeys.asAdmin()
                .when().delete("/api/v1/accounts/" + accountId)
                .then().statusCode(204);
        accountId = null;

        wiremock.verify(1, postRequestedFor(urlPathEqualTo("/revoke"))
                .withRequestBody(containing("token=yt-it-refresh")));
    }

    private void makeDue(UUID id) throws Exception {
        try (Connection db = database();
                PreparedStatement update = db.prepareStatement("update publication set scheduled_at = ? where id = ?")) {
            update.setTimestamp(1, Timestamp.from(Instant.now().minusSeconds(1)));
            update.setObject(2, id);
            assertEquals(1, update.executeUpdate());
        }
    }

    private String awaitStatus(UUID id) throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(45).toNanos();
        String lastBody = "";
        while (System.nanoTime() < deadline) {
            var response = ApiKeys.withKey(ApiKeys.secretWith("reader"))
                    .when().get("/api/v1/publications/" + id)
                    .then().statusCode(200)
                    .extract().response();
            lastBody = response.asString();
            String status = response.path("status");
            if ("PUBLISHED".equals(status) || "FAILED".equals(status) || "NEEDS_ATTENTION".equals(status)) {
                return status;
            }
            Thread.sleep(100);
        }
        throw new AssertionError("YouTube publication did not finish before timeout: " + lastBody);
    }

    private Connection database() throws Exception {
        Map<String, String> properties = devServices.devServicesProperties();
        Properties credentials = new Properties();
        credentials.setProperty("user", SecurityTestResource.OWNER_DB_USER);
        credentials.setProperty("password", SecurityTestResource.OWNER_DB_PASSWORD);
        return new Driver().connect(properties.get("quarkus.datasource.jdbc.url"), credentials);
    }

    private static Map<String, String> parseQuery(URI uri) {
        return Arrays.stream(uri.getQuery().split("&"))
                .map(part -> part.split("=", 2))
                .collect(Collectors.toMap(
                        pair -> URLDecoder.decode(pair[0], StandardCharsets.UTF_8),
                        pair -> pair.length == 1 ? "" : URLDecoder.decode(pair[1], StandardCharsets.UTF_8)));
    }

    public static final class PackagedProfile implements QuarkusTestProfile {

        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of(
                    "quarkus.arc.exclude-types",
                    "dev.omatheusmesmo.ahem.support.FakeNonRefreshableOAuthProvider,dev.omatheusmesmo.ahem.support.FakeOAuthProvider,dev.omatheusmesmo.ahem.adapter.out.network.x.XOAuthProvider,dev.omatheusmesmo.ahem.adapter.out.network.x.XPublisher,dev.omatheusmesmo.ahem.adapter.out.network.linkedin.LinkedInOAuthProvider,dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramOAuthProvider,dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramAccountHealthEnricher,dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramCarouselPublisher",
                    "quarkus.scheduler.enabled", "true",
                    "ahem.scheduler.poll-interval", "200ms",
                    "ahem.networks.youtube.enabled", "true",
                    "ahem.networks.youtube.client-id", "fake-google-client",
                    "ahem.networks.youtube.client-secret", "fake-google-secret");
        }
    }
}
