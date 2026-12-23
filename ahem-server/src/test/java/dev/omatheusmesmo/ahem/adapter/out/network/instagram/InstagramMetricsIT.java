package dev.omatheusmesmo.ahem.adapter.out.network.instagram;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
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
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.stream.Collectors;

import org.hamcrest.Matchers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.postgresql.Driver;

import com.github.tomakehurst.wiremock.client.WireMock;

import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.OAuthTestResource;
import dev.omatheusmesmo.ahem.support.SecurityTestResource;
import io.quarkiverse.wiremock.devservice.ConnectWireMock;
import io.quarkus.test.common.DevServicesContext;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusIntegrationTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import io.restassured.http.ContentType;
import io.restassured.response.Response;

@QuarkusIntegrationTest
@QuarkusTestResource(OAuthTestResource.class)
@ConnectWireMock(restClient = "instagram-oauth")
@ConnectWireMock(restClient = "instagram-graph")
@TestProfile(InstagramMetricsIT.PackagedProfile.class)
class InstagramMetricsIT {

    private static final String VERSION = "/v27.0";
    private static final String LONG_LIVED_SECONDS = "5184000";

    WireMock wiremock;
    DevServicesContext devServices;

    private UUID accountId;
    private UUID seriesId;

    @BeforeEach
    void resetWireMock() {
        wiremock.resetMappings();
        wiremock.resetRequests();
    }

    @AfterEach
    void cleanDatabase() throws Exception {
        if (accountId != null) {
            try (Connection db = database()) {
                try (PreparedStatement statement = db.prepareStatement(
                        "delete from publication where account_id = ?")) {
                    statement.setObject(1, accountId);
                    statement.executeUpdate();
                }
                try (PreparedStatement statement = db.prepareStatement(
                        "delete from credential where account_id = ?")) {
                    statement.setObject(1, accountId);
                    statement.executeUpdate();
                }
                try (PreparedStatement statement = db.prepareStatement(
                        "delete from social_account where id = ?")) {
                    statement.setObject(1, accountId);
                    statement.executeUpdate();
                }
            }
            accountId = null;
        }
        if (seriesId != null) {
            try (Connection db = database()) {
                try (PreparedStatement statement = db.prepareStatement(
                        "delete from post where series_id = ?")) {
                    statement.setObject(1, seriesId);
                    statement.executeUpdate();
                }
                try (PreparedStatement statement = db.prepareStatement(
                        "delete from series where id = ?")) {
                    statement.setObject(1, seriesId);
                    statement.executeUpdate();
                }
            }
            seriesId = null;
        }
    }

    @Test
    void collectsInstagramInsightsAndComputesSeriesSavesPer1000InPackagedApplication() throws Exception {
        String instagramUserId = "ig-metrics-it-" + UUID.randomUUID();
        wiremock.register(post(urlEqualTo("/oauth/access_token"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("{\"access_token\":\"ig-it-short\",\"user_id\":17841400000000000,"
                                + "\"permissions\":\"instagram_business_basic,instagram_business_manage_insights\"}")));
        wiremock.register(get(urlPathEqualTo("/access_token"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("{\"access_token\":\"ig-it-long\",\"token_type\":\"bearer\","
                                + "\"expires_in\":" + LONG_LIVED_SECONDS + "}")));
        wiremock.register(get(urlPathEqualTo(VERSION + "/me"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("{\"user_id\":\"" + instagramUserId
                                + "\",\"username\":\"ig.metrics.it\",\"account_type\":\"BUSINESS\"}")));

        wiremock.register(get(urlPathEqualTo(VERSION + "/ig-it-carousel/insights"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("""
                                {
                                  "data": [
                                    {"name": "views", "values": [{"value": 2000}]},
                                    {"name": "likes", "total_value": {"value": 150}},
                                    {"name": "comments", "values": [{"value": 18}]},
                                    {"name": "shares", "total_value": {"value": 12}},
                                    {"name": "saved", "total_value": {"value": 50}},
                                    {"name": "profile_visits", "values": [{"value": 30}]},
                                    {"name": "follows", "total_value": {"value": 8}}
                                  ]
                                }
                                """)));

        wiremock.register(get(urlPathEqualTo(VERSION + "/ig-it-reel/insights"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("""
                                {
                                  "data": [
                                    {"name": "views", "total_value": {"value": 3600}},
                                    {"name": "likes", "values": [{"value": 220}]},
                                    {"name": "comments", "total_value": {"value": 14}},
                                    {"name": "shares", "values": [{"value": 21}]},
                                    {"name": "saved", "total_value": {"value": 72}},
                                    {"name": "ig_reels_avg_watch_time", "values": [{"value": 12450}]}
                                  ]
                                }
                                """)));

        accountId = connectInstagramAccount(instagramUserId);

        String slug = "ig-it-" + UUID.randomUUID().toString().substring(0, 8);
        String seriesIdRaw = ApiKeys.withKey(ApiKeys.secretWith("editor"))
                .contentType(ContentType.JSON)
                .body(Map.of("slug", slug, "title", "Instagram IT Series", "timezone", "America/Sao_Paulo"))
                .when().post("/api/v1/series")
                .then().statusCode(201)
                .extract().path("id");
        seriesId = UUID.fromString(seriesIdRaw);

        Instant publishedAt = Instant.now().minus(Duration.ofHours(48)).minus(Duration.ofMinutes(5));
        UUID postId = createPost(seriesId, 1, "post-01", "IG Carousel IT");
        UUID carouselPubId = createPublishedPublication(postId, accountId, "INSTAGRAM_CAROUSEL",
                "ig-it-carousel", "https://www.instagram.com/p/ig-it-carousel/", publishedAt);
        UUID reelPubId = createPublishedPublication(null, accountId, "INSTAGRAM_REEL",
                "ig-it-reel", "https://www.instagram.com/reel/ig-it-reel/", publishedAt);

        ApiKeys.withKey(ApiKeys.secretWith("editor"))
                .when().post("/api/v1/publications/" + carouselPubId + "/metrics/collect")
                .then().statusCode(201)
                .body("source", Matchers.equalTo("API"))
                .body("impressions", Matchers.equalTo(2000))
                .body("likes", Matchers.equalTo(150))
                .body("comments", Matchers.equalTo(18))
                .body("reposts", Matchers.equalTo(12))
                .body("saves", Matchers.equalTo(50))
                .body("profileVisits", Matchers.equalTo(30))
                .body("follows", Matchers.equalTo(8))
                .body("videoViews", nullValue())
                .body("note", containsString("views"));

        Response reelResponse = ApiKeys.withKey(ApiKeys.secretWith("editor"))
                .when().post("/api/v1/publications/" + reelPubId + "/metrics/collect")
                .then().statusCode(201)
                .body("source", Matchers.equalTo("API"))
                .body("impressions", Matchers.equalTo(3600))
                .body("videoViews", Matchers.equalTo(3600))
                .body("likes", Matchers.equalTo(220))
                .body("comments", Matchers.equalTo(14))
                .body("reposts", Matchers.equalTo(21))
                .body("saves", Matchers.equalTo(72))
                .body("note", containsString("views"))
                .extract().response();
        assertEquals(12.45, reelResponse.jsonPath().getDouble("avgWatchSeconds"), 0.0001);

        Response seriesResponse = ApiKeys.withKey(ApiKeys.secretWith("reader"))
                .when().get("/api/v1/series/" + slug + "/metrics")
                .then().statusCode(200)
                .body("rows", hasSize(1))
                .body("rows[0].impressions", Matchers.equalTo(2000))
                .body("rows[0].saves", Matchers.equalTo(50))
                .extract().response();
        assertEquals(25.0, seriesResponse.jsonPath().getDouble("rows[0].savesPer1000"), 0.0001);
    }

    private UUID connectInstagramAccount(String instagramUserId) {
        String authUrl = ApiKeys.asAdmin()
                .when().post("/api/v1/accounts/connect/instagram")
                .then().statusCode(200)
                .extract().path("authorizationUrl");
        Map<String, String> query = parseQuery(URI.create(authUrl));

        given()
                .queryParam("code", "ig-metrics-it-code")
                .queryParam("state", query.get("state"))
                .redirects().follow(false)
                .when().get("/oauth/callback/instagram")
                .then().statusCode(303);

        String id = ApiKeys.withKey(ApiKeys.secretWith("reader"))
                .queryParam("size", 100)
                .when().get("/api/v1/accounts")
                .then().statusCode(200)
                .extract().path("find { it.externalId == '" + instagramUserId + "' }.id");
        return UUID.fromString(id);
    }

    private UUID createPost(UUID targetSeriesId, int ordinal, String slug, String title) throws Exception {
        UUID postId = UUID.randomUUID();
        try (Connection db = database();
                PreparedStatement insertPost = db.prepareStatement(
                        "insert into post (id, series_id, ordinal, slug, title) values (?, ?, ?, ?, ?)")) {
            insertPost.setObject(1, postId);
            insertPost.setObject(2, targetSeriesId);
            insertPost.setInt(3, ordinal);
            insertPost.setString(4, slug);
            insertPost.setString(5, title);
            assertEquals(1, insertPost.executeUpdate());
        }
        return postId;
    }

    private UUID createPublishedPublication(
            UUID postId,
            UUID targetAccountId,
            String format,
            String externalId,
            String permalink,
            Instant publishedAt) throws Exception {
        UUID pubId = UUID.randomUUID();
        UUID itemId = UUID.randomUUID();
        Timestamp ts = Timestamp.from(publishedAt);
        try (Connection db = database()) {
            try (PreparedStatement insertPub = db.prepareStatement(
                    "insert into publication (owner_user_id, id, post_id, account_id, network, format, status, published_at, "
                            + "external_id, permalink, ai_generated, version, created_at, updated_at) "
                            + "values ((select id from app_user where instance_role = 'INSTANCE_ADMIN' order by created_at, id limit 1), ?, ?, ?, 'INSTAGRAM', ?, 'PUBLISHED', ?, ?, ?, false, 0, ?, ?)")) {
                insertPub.setObject(1, pubId);
                insertPub.setObject(2, postId);
                insertPub.setObject(3, targetAccountId);
                insertPub.setString(4, format);
                insertPub.setTimestamp(5, ts);
                insertPub.setString(6, externalId);
                insertPub.setString(7, permalink);
                insertPub.setTimestamp(8, ts);
                insertPub.setTimestamp(9, ts);
                assertEquals(1, insertPub.executeUpdate());
            }
            try (PreparedStatement insertItem = db.prepareStatement(
                    "insert into publication_item (id, publication_id, position, title, text) "
                            + "values (?, ?, 0, ?, ?)")) {
                insertItem.setObject(1, itemId);
                insertItem.setObject(2, pubId);
                insertItem.setString(3, "Instagram Metrics IT");
                insertItem.setString(4, "Instagram Metrics IT Body");
                assertEquals(1, insertItem.executeUpdate());
            }
        }
        return pubId;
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
                    "dev.omatheusmesmo.ahem.support.FakeMetricsPort,dev.omatheusmesmo.ahem.support.FakePublisher,dev.omatheusmesmo.ahem.support.FakeOAuthProvider,dev.omatheusmesmo.ahem.support.FakeNonRefreshableOAuthProvider,dev.omatheusmesmo.ahem.adapter.out.network.x.XOAuthProvider,dev.omatheusmesmo.ahem.adapter.out.network.x.XPublisher,dev.omatheusmesmo.ahem.adapter.out.network.x.XMetrics,dev.omatheusmesmo.ahem.adapter.out.network.linkedin.LinkedInOAuthProvider,dev.omatheusmesmo.ahem.adapter.out.network.youtube.YouTubeOAuthProvider,dev.omatheusmesmo.ahem.adapter.out.network.youtube.YouTubePublisher,dev.omatheusmesmo.ahem.adapter.out.network.youtube.YouTubeAccountHealthEnricher,dev.omatheusmesmo.ahem.adapter.out.network.youtube.YouTubeMetrics,dev.omatheusmesmo.ahem.adapter.out.network.youtube.YouTubeMetricsReconfirmationJob",
                    "ahem.networks.instagram.enabled", "true",
                    "ahem.networks.instagram.client-id", "fake-instagram-client",
                    "ahem.networks.instagram.client-secret", "fake-instagram-secret");
        }
    }
}
