package dev.omatheusmesmo.ahem.adapter.out.network.instagram;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.containing;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.notContaining;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.is;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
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

import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder;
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
@ConnectWireMock(restClient = "instagram-oauth")
@ConnectWireMock(restClient = "instagram-graph")
@TestProfile(InstagramCarouselPublisherIT.InstagramPublisherIntegrationProfile.class)
class InstagramCarouselPublisherIT {

    private static final String VERSION = "/v27.0";
    private static final String LONG_LIVED_SECONDS = "5184000";

    WireMock wiremock;
    DevServicesContext devServices;

    private UUID accountId;
    private UUID publicationId;
    private final List<UUID> mediaIds = new ArrayList<>();

    @BeforeEach
    void resetWireMock() {
        wiremock.resetMappings();
        wiremock.resetRequests();
    }

    @AfterEach
    void cleanDatabase() throws Exception {
        if (accountId != null) {
            try (Connection db = database()) {
                try (PreparedStatement deletePublications = db.prepareStatement(
                        "delete from publication where account_id = ?")) {
                    deletePublications.setObject(1, accountId);
                    deletePublications.executeUpdate();
                }
                try (PreparedStatement deleteCredentials = db.prepareStatement(
                        "delete from credential where account_id = ?")) {
                    deleteCredentials.setObject(1, accountId);
                    deleteCredentials.executeUpdate();
                }
                try (PreparedStatement deleteAccount = db.prepareStatement(
                        "delete from social_account where id = ?")) {
                    deleteAccount.setObject(1, accountId);
                    deleteAccount.executeUpdate();
                }
            }
        }
        for (UUID mediaId : mediaIds) {
            ApiKeys.withKey(ApiKeys.secretWith("editor"))
                    .when().delete("/api/v1/media/" + mediaId);
        }
    }

    @Test
    void publishesTwoSlideCarouselInPackagedApplication() throws Exception {
        String instagramUserId = "ig-carousel-" + UUID.randomUUID();
        stubOAuth(instagramUserId);
        String authorizationUrl = ApiKeys.asAdmin()
                .when().post("/api/v1/accounts/connect/instagram")
                .then().statusCode(200)
                .extract().path("authorizationUrl");
        Map<String, String> authorizationQuery = parseQuery(URI.create(authorizationUrl));

        given()
                .queryParam("code", "carousel-auth-code")
                .queryParam("state", authorizationQuery.get("state"))
                .redirects().follow(false)
                .when().get("/oauth/callback/instagram")
                .then().statusCode(303);

        String accountIdRaw = ApiKeys.withKey(ApiKeys.secretWith("reader"))
                .queryParam("size", 100)
                .when().get("/api/v1/accounts")
                .then().statusCode(200)
                .extract().path("find { it.externalId == '" + instagramUserId + "' }.id");
        accountId = UUID.fromString(accountIdRaw);

        UUID firstImage = uploadImage("carousel-1.png", MediaFixtures.transparentPng(1080, 1080));
        UUID secondImage = uploadImage("carousel-2.png", MediaFixtures.transparentPng(1081, 1080));
        stubGraphPublishing(instagramUserId);

        String caption = "Native carousel integration";
        List<Map<String, Object>> media = List.of(
                Map.of("mediaAssetId", firstImage, "position", 0, "role", "PRIMARY"),
                Map.of("mediaAssetId", secondImage, "position", 1, "role", "PRIMARY"));
        publicationId = UUID.fromString(ApiKeys.withKey(ApiKeys.secretWith("editor"))
                .contentType(ContentType.JSON)
                .body(Map.of(
                        "accountId", accountId,
                        "format", "INSTAGRAM_CAROUSEL",
                        "aiGenerated", true,
                        "items", List.of(Map.of(
                                "position", 0,
                                "text", caption,
                                "media", media))))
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
        makePublicationDue(publicationId);

        String publishedResponse = awaitPublicationStatus(publicationId);
        assertEquals("PUBLISHED", ApiKeys.withKey(ApiKeys.secretWith("reader"))
                .when().get("/api/v1/publications/" + publicationId)
                .then().statusCode(200)
                .extract().path("status"), publishedResponse);

        wiremock.verify(2, postRequestedFor(urlPathEqualTo(VERSION + "/" + instagramUserId + "/media"))
                .withRequestBody(containing("is_carousel_item=true"))
                .withRequestBody(notContaining("is_ai_generated")));
        wiremock.verify(1, postRequestedFor(urlPathEqualTo(VERSION + "/" + instagramUserId + "/media"))
                .withRequestBody(containing("media_type=CAROUSEL"))
                .withRequestBody(containing("children=carousel-child-1%2Ccarousel-child-2"))
                .withRequestBody(containing("is_ai_generated=true")));
        wiremock.verify(1, postRequestedFor(urlPathEqualTo(VERSION + "/" + instagramUserId + "/media_publish"))
                .withRequestBody(containing("creation_id=carousel-container")));
        wiremock.verify(1, getRequestedFor(urlPathEqualTo(VERSION + "/carousel-media"))
                .withQueryParam("fields", equalTo("permalink")));
    }

    @Test
    void publishesSingleReelInPackagedApplication() throws Exception {
        String instagramUserId = "ig-reel-" + UUID.randomUUID();
        stubOAuth(instagramUserId);
        String authorizationUrl = ApiKeys.asAdmin()
                .when().post("/api/v1/accounts/connect/instagram")
                .then().statusCode(200)
                .extract().path("authorizationUrl");
        Map<String, String> authorizationQuery = parseQuery(URI.create(authorizationUrl));

        given()
                .queryParam("code", "reel-auth-code")
                .queryParam("state", authorizationQuery.get("state"))
                .redirects().follow(false)
                .when().get("/oauth/callback/instagram")
                .then().statusCode(303);

        String accountIdRaw = ApiKeys.withKey(ApiKeys.secretWith("reader"))
                .queryParam("size", 100)
                .when().get("/api/v1/accounts")
                .then().statusCode(200)
                .extract().path("find { it.externalId == '" + instagramUserId + "' }.id");
        accountId = UUID.fromString(accountIdRaw);

        UUID videoId = uploadVideo("reel.mp4", MediaFixtures.mp4Header(1080, 1920, 1000, 30_000));
        stubGraphReelPublishing(instagramUserId);
        publicationId = UUID.fromString(ApiKeys.withKey(ApiKeys.secretWith("editor"))
                .contentType(ContentType.JSON)
                .body(Map.of(
                        "accountId", accountId,
                        "format", "INSTAGRAM_REEL",
                        "items", List.of(Map.of(
                                "position", 0,
                                "text", "Native Reel integration",
                                "media", List.of(Map.of(
                                        "mediaAssetId", videoId,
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
        makePublicationDue(publicationId);

        String publishedResponse = awaitPublicationStatus(publicationId);
        assertEquals("PUBLISHED", ApiKeys.withKey(ApiKeys.secretWith("reader"))
                .when().get("/api/v1/publications/" + publicationId)
                .then().statusCode(200)
                .extract().path("status"), publishedResponse);
        wiremock.verify(1, postRequestedFor(urlPathEqualTo(VERSION + "/" + instagramUserId + "/media"))
                .withRequestBody(containing("media_type=REELS"))
                .withRequestBody(containing("video_url="))
                .withRequestBody(containing("share_to_feed=true"))
                .withRequestBody(containing("thumb_offset=2500")));
        wiremock.verify(1, getRequestedFor(urlPathEqualTo(VERSION + "/reel-container"))
                .withQueryParam("fields", equalTo("status_code,status")));
        wiremock.verify(1, postRequestedFor(urlPathEqualTo(VERSION + "/" + instagramUserId + "/media_publish"))
                .withRequestBody(containing("creation_id=reel-container")));
    }

    @Test
    void publishesSingleImageWithAltTextInPackagedApplication() throws Exception {
        String instagramUserId = "ig-image-" + UUID.randomUUID();
        stubOAuth(instagramUserId);
        String authorizationUrl = ApiKeys.asAdmin()
                .when().post("/api/v1/accounts/connect/instagram")
                .then().statusCode(200)
                .extract().path("authorizationUrl");
        Map<String, String> authorizationQuery = parseQuery(URI.create(authorizationUrl));

        given()
                .queryParam("code", "image-auth-code")
                .queryParam("state", authorizationQuery.get("state"))
                .redirects().follow(false)
                .when().get("/oauth/callback/instagram")
                .then().statusCode(303);

        String accountIdRaw = ApiKeys.withKey(ApiKeys.secretWith("reader"))
                .queryParam("size", 100)
                .when().get("/api/v1/accounts")
                .then().statusCode(200)
                .extract().path("find { it.externalId == '" + instagramUserId + "' }.id");
        accountId = UUID.fromString(accountIdRaw);

        UUID image = uploadImage("single.png", MediaFixtures.transparentPng(1082, 1080));
        stubGraphImagePublishing(instagramUserId);
        List<Map<String, Object>> media = List.of(Map.of("mediaAssetId", image, "position", 0, "role", "PRIMARY"));

        ApiKeys.withKey(ApiKeys.secretWith("editor"))
                .contentType(ContentType.JSON)
                .body(Map.of(
                        "accountId", accountId,
                        "format", "INSTAGRAM_IMAGE",
                        "items", List.of(Map.of(
                                "position", 0,
                                "text", "Too long alt text",
                                "altText", "a".repeat(1001),
                                "media", media))))
                .when().post("/api/v1/publications")
                .then().statusCode(400);

        publicationId = UUID.fromString(ApiKeys.withKey(ApiKeys.secretWith("editor"))
                .contentType(ContentType.JSON)
                .body(Map.of(
                        "accountId", accountId,
                        "format", "INSTAGRAM_IMAGE",
                        "items", List.of(Map.of(
                                "position", 0,
                                "text", "Native image integration",
                                "altText", "A transparent square",
                                "media", media))))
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
        makePublicationDue(publicationId);

        awaitPublicationStatus(publicationId);
        ApiKeys.withKey(ApiKeys.secretWith("reader"))
                .when().get("/api/v1/publications/" + publicationId)
                .then().statusCode(200)
                .body("status", is("PUBLISHED"))
                .body("permalink", is("https://www.instagram.com/p/image-media/"))
                .body("items[0].altText", is("A transparent square"));
        wiremock.verify(1, postRequestedFor(urlPathEqualTo(VERSION + "/" + instagramUserId + "/media"))
                .withRequestBody(containing("image_url="))
                .withRequestBody(containing("alt_text=" + encoded("A transparent square"))));
        wiremock.verify(1, postRequestedFor(urlPathEqualTo(VERSION + "/" + instagramUserId + "/media_publish"))
                .withRequestBody(containing("creation_id=image-container")));
    }

    private void stubGraphImagePublishing(String instagramUserId) {
        wiremock.register(get(urlPathEqualTo(VERSION + "/" + instagramUserId + "/content_publishing_limit"))
                .willReturn(json("{\"data\":[{\"quota_usage\":0,\"config\":{\"quota_total\":100,"
                        + "\"quota_duration\":86400}}]}")));
        wiremock.register(post(urlPathEqualTo(VERSION + "/" + instagramUserId + "/media"))
                .withRequestBody(containing("single.jpg"))
                .willReturn(json("{\"id\":\"image-container\"}")));
        wiremock.register(get(urlPathEqualTo(VERSION + "/image-container"))
                .withQueryParam("fields", equalTo("status_code,status"))
                .willReturn(json("{\"status_code\":\"FINISHED\"}")));
        wiremock.register(get(urlPathEqualTo(VERSION + "/" + instagramUserId + "/media"))
                .willReturn(json(fullPageOfOlderMedia())));
        wiremock.register(post(urlPathEqualTo(VERSION + "/" + instagramUserId + "/media_publish"))
                .withRequestBody(containing("creation_id=image-container"))
                .willReturn(json("{\"id\":\"image-media\"}")));
        wiremock.register(get(urlPathEqualTo(VERSION + "/image-media"))
                .withQueryParam("fields", equalTo("permalink"))
                .willReturn(json("{\"permalink\":\"https://www.instagram.com/p/image-media/\"}")));
    }

    private void stubOAuth(String instagramUserId) {
        wiremock.register(post(urlEqualTo("/oauth/access_token"))
                .willReturn(json("{\"access_token\":\"ig-short-lived\",\"user_id\":17841400000000000,"
                        + "\"permissions\":\"instagram_business_basic\"}")));
        wiremock.register(get(urlPathEqualTo("/access_token"))
                .willReturn(json("{\"access_token\":\"ig-long-lived\",\"token_type\":\"bearer\","
                        + "\"expires_in\":" + LONG_LIVED_SECONDS + "}")));
        wiremock.register(get(urlPathEqualTo(VERSION + "/me"))
                .willReturn(json("{\"user_id\":\"" + instagramUserId
                        + "\",\"username\":\"carousel.publisher\",\"account_type\":\"BUSINESS\"}")));
    }

    private void stubGraphPublishing(String instagramUserId) {
        String children = encoded("carousel-child-1,carousel-child-2");
        wiremock.register(get(urlPathEqualTo(VERSION + "/" + instagramUserId + "/content_publishing_limit"))
                .willReturn(json("{\"data\":[{\"quota_usage\":0,\"config\":{\"quota_total\":100,"
                        + "\"quota_duration\":86400}}]}")));
        wiremock.register(post(urlPathEqualTo(VERSION + "/" + instagramUserId + "/media"))
                .withRequestBody(containing("is_carousel_item=true"))
                .withRequestBody(containing("carousel-1.jpg"))
                .withRequestBody(notContaining("is_ai_generated"))
                .willReturn(json("{\"id\":\"carousel-child-1\"}")));
        wiremock.register(post(urlPathEqualTo(VERSION + "/" + instagramUserId + "/media"))
                .withRequestBody(containing("is_carousel_item=true"))
                .withRequestBody(containing("carousel-2.jpg"))
                .withRequestBody(notContaining("is_ai_generated"))
                .willReturn(json("{\"id\":\"carousel-child-2\"}")));
        wiremock.register(get(urlPathEqualTo(VERSION + "/carousel-child-1"))
                .withQueryParam("fields", equalTo("status_code,status"))
                .willReturn(json("{\"status_code\":\"FINISHED\"}")));
        wiremock.register(get(urlPathEqualTo(VERSION + "/carousel-child-2"))
                .withQueryParam("fields", equalTo("status_code,status"))
                .willReturn(json("{\"status_code\":\"FINISHED\"}")));
        wiremock.register(post(urlPathEqualTo(VERSION + "/" + instagramUserId + "/media"))
                .withRequestBody(containing("media_type=CAROUSEL"))
                .withRequestBody(containing("children=" + children))
                .withRequestBody(containing("is_ai_generated=true"))
                .willReturn(json("{\"id\":\"carousel-container\"}")));
        wiremock.register(get(urlPathEqualTo(VERSION + "/carousel-container"))
                .withQueryParam("fields", equalTo("status_code,status"))
                .willReturn(json("{\"status_code\":\"FINISHED\"}")));
        wiremock.register(get(urlPathEqualTo(VERSION + "/" + instagramUserId + "/media"))
                .willReturn(json(fullPageOfOlderMedia())));
        wiremock.register(post(urlPathEqualTo(VERSION + "/" + instagramUserId + "/media_publish"))
                .withRequestBody(containing("creation_id=carousel-container"))
                .willReturn(json("{\"id\":\"carousel-media\"}")));
        wiremock.register(get(urlPathEqualTo(VERSION + "/carousel-media"))
                .withQueryParam("fields", equalTo("permalink"))
                .willReturn(json("{\"permalink\":\"https://www.instagram.com/p/carousel-media/\"}")));
    }

    private void stubGraphReelPublishing(String instagramUserId) {
        wiremock.register(get(urlPathEqualTo(VERSION + "/" + instagramUserId + "/content_publishing_limit"))
                .willReturn(json("{\"data\":[{\"quota_usage\":0,\"config\":{\"quota_total\":100,"
                        + "\"quota_duration\":86400}}]}")));
        wiremock.register(post(urlPathEqualTo(VERSION + "/" + instagramUserId + "/media"))
                .withRequestBody(containing("media_type=REELS"))
                .withRequestBody(containing("video_url="))
                .willReturn(json("{\"id\":\"reel-container\"}")));
        wiremock.register(get(urlPathEqualTo(VERSION + "/reel-container"))
                .withQueryParam("fields", equalTo("status_code,status"))
                .willReturn(json("{\"status_code\":\"FINISHED\",\"status\":\"FINISHED\"}")));
        wiremock.register(get(urlPathEqualTo(VERSION + "/" + instagramUserId + "/media"))
                .willReturn(json(fullPageOfOlderMedia())));
        wiremock.register(post(urlPathEqualTo(VERSION + "/" + instagramUserId + "/media_publish"))
                .withRequestBody(containing("creation_id=reel-container"))
                .willReturn(json("{\"id\":\"reel-media\"}")));
        wiremock.register(get(urlPathEqualTo(VERSION + "/reel-media"))
                .withQueryParam("fields", equalTo("permalink"))
                .willReturn(json("{\"permalink\":\"https://www.instagram.com/reel/reel-media/\"}")));
    }

    private static String fullPageOfOlderMedia() {
        return InstagramMediaPages.page(InstagramMediaPages.entries(InstagramMediaPages.PAGE_SIZE,
                Instant.now().minus(Duration.ofDays(1)), Duration.ofHours(1)));
    }

    private UUID uploadImage(String filename, byte[] image) {
        UUID id = UUID.fromString(ApiKeys.withKey(ApiKeys.secretWith("editor"))
                .multiPart("file", filename, image, "image/png")
                .when().post("/api/v1/media")
                .then().statusCode(201)
                .extract().path("id"));
        mediaIds.add(id);
        return id;
    }

    private UUID uploadVideo(String filename, byte[] video) {
        UUID id = UUID.fromString(ApiKeys.withKey(ApiKeys.secretWith("editor"))
                .multiPart("file", filename, video, "video/mp4")
                .when().post("/api/v1/media")
                .then().statusCode(201)
                .extract().path("id"));
        mediaIds.add(id);
        return id;
    }

    private void makePublicationDue(UUID id) throws Exception {
        try (Connection db = database();
                PreparedStatement update = db.prepareStatement("update publication set scheduled_at = ? where id = ?")) {
            update.setTimestamp(1, Timestamp.from(Instant.now().minusSeconds(1)));
            update.setObject(2, id);
            assertEquals(1, update.executeUpdate());
        }
    }

    private String awaitPublicationStatus(UUID id) throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(45).toNanos();
        String responseBody = "";
        while (System.nanoTime() < deadline) {
            var response = ApiKeys.withKey(ApiKeys.secretWith("reader"))
                    .when().get("/api/v1/publications/" + id)
                    .then().statusCode(200)
                    .extract().response();
            responseBody = response.asString();
            String status = response.path("status");
            if ("PUBLISHED".equals(status) || "FAILED".equals(status) || "NEEDS_ATTENTION".equals(status)) {
                return responseBody;
            }
            Thread.sleep(100);
        }
        throw new AssertionError("Instagram carousel was not published before timeout: " + responseBody);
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

    private static String encoded(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private static ResponseDefinitionBuilder json(String body) {
        return aResponse().withStatus(200).withHeader("Content-Type", "application/json").withBody(body);
    }

    public static final class InstagramPublisherIntegrationProfile implements QuarkusTestProfile {

        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of(
                    "quarkus.arc.exclude-types",
                    "dev.omatheusmesmo.ahem.support.FakeNonRefreshableOAuthProvider,dev.omatheusmesmo.ahem.support.FakeOAuthProvider,dev.omatheusmesmo.ahem.adapter.out.network.x.XOAuthProvider,dev.omatheusmesmo.ahem.adapter.out.network.x.XPublisher,dev.omatheusmesmo.ahem.adapter.out.network.linkedin.LinkedInOAuthProvider",
                    "quarkus.scheduler.enabled", "true",
                    "ahem.scheduler.poll-interval", "200ms",
                    "ahem.networks.instagram.reel-poll-interval", "1s",
                    "ahem.networks.instagram.share-to-feed", "true",
                    "ahem.networks.instagram.reel-thumb-offset-ms", "2500",
                    "ahem.public-base-url", "https://public.test");
        }
    }
}
