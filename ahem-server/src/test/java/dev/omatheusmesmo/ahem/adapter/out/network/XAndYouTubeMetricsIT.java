package dev.omatheusmesmo.ahem.adapter.out.network;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.Timestamp;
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

import dev.omatheusmesmo.ahem.adapter.out.network.youtube.YouTubeOAuthProvider;
import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.OAuthTestResource;
import dev.omatheusmesmo.ahem.support.SecurityTestResource;
import io.quarkiverse.wiremock.devservice.ConnectWireMock;
import io.quarkus.test.common.DevServicesContext;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusIntegrationTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;

@QuarkusIntegrationTest
@QuarkusTestResource(OAuthTestResource.class)
@ConnectWireMock(restClient = "x-api")
@ConnectWireMock(restClient = "google-oauth")
@ConnectWireMock(restClient = "youtube-api")
@ConnectWireMock(restClient = "youtube-analytics-api")
@TestProfile(XAndYouTubeMetricsIT.PackagedProfile.class)
class XAndYouTubeMetricsIT {

    WireMock wiremock;
    DevServicesContext devServices;

    private UUID xAccountId;
    private UUID youtubeAccountId;

    @BeforeEach
    void resetWireMock() {
        wiremock.resetMappings();
        wiremock.resetRequests();
    }

    @AfterEach
    void cleanDatabase() throws Exception {
        deleteAccount(xAccountId);
        deleteAccount(youtubeAccountId);
        xAccountId = null;
        youtubeAccountId = null;
    }

    @Test
    void collectsMetricsFromXAndYouTubeStubsInPackagedApplication() throws Exception {
        String xExternalId = "x-it-" + UUID.randomUUID();
        String ytChannelId = "UC_metrics_it_" + UUID.randomUUID();

        wiremock.register(post(urlPathEqualTo("/2/oauth2/token"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("{\"access_token\":\"x-it-access\",\"expires_in\":7200,"
                                + "\"refresh_token\":\"x-it-refresh\",\"refresh_token_expires_in\":2592000}")));
        wiremock.register(get(urlPathEqualTo("/2/users/me"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("{\"data\":{\"id\":\"" + xExternalId
                                + "\",\"username\":\"xit\",\"name\":\"X IT\"}}")));
        wiremock.register(get(urlPathEqualTo("/2/tweets"))
                .withQueryParam("ids", WireMock.equalTo("5001"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("""
                                {
                                  "data": [
                                    {
                                      "id": "5001",
                                      "public_metrics": {
                                        "impression_count": 500,
                                        "like_count": 15,
                                        "reply_count": 3,
                                        "retweet_count": 4,
                                        "quote_count": 1,
                                        "bookmark_count": 6
                                      },
                                      "non_public_metrics": {
                                        "impression_count": 510,
                                        "url_link_clicks": 8,
                                        "user_profile_clicks": 5
                                      }
                                    }
                                  ]
                                }
                                """)));

        wiremock.register(post(urlPathEqualTo("/token"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("{\"access_token\":\"yt-it-access\",\"expires_in\":3600,"
                                + "\"refresh_token\":\"yt-it-refresh\","
                                + "\"scope\":\"https://www.googleapis.com/auth/youtube.upload "
                                + "https://www.googleapis.com/auth/youtube.readonly "
                                + YouTubeOAuthProvider.ANALYTICS_SCOPE + "\"}")));
        wiremock.register(get(urlPathEqualTo("/youtube/v3/channels"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("{\"items\":[{\"id\":\"" + ytChannelId
                                + "\",\"snippet\":{\"title\":\"YT IT\",\"customUrl\":\"@ytit\"}}]}")));
        wiremock.register(get(urlPathEqualTo("/youtube/v3/videos"))
                .withQueryParam("id", WireMock.equalTo("yt-it-video"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("{\"items\":[{\"id\":\"yt-it-video\","
                                + "\"status\":{\"privacyStatus\":\"public\"},"
                                + "\"statistics\":{\"viewCount\":\"3200\",\"likeCount\":\"95\",\"commentCount\":\"12\"}}]}")));
        wiremock.register(get(urlPathEqualTo("/v2/reports"))
                .withQueryParam("filters", WireMock.equalTo("video==yt-it-video"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("""
                                {
                                  "columnHeaders": [
                                    {"name": "views", "columnType": "METRIC", "dataType": "INTEGER"},
                                    {"name": "averageViewDuration", "columnType": "METRIC", "dataType": "FLOAT"},
                                    {"name": "shares", "columnType": "METRIC", "dataType": "INTEGER"},
                                    {"name": "subscribersGained", "columnType": "METRIC", "dataType": "INTEGER"}
                                  ],
                                  "rows": [[3200, 55.25, 11, 6]]
                                }
                                """)));

        xAccountId = connectAccount("x", "x-it-code", xExternalId);
        youtubeAccountId = connectAccount("youtube", "yt-it-code", ytChannelId);

        UUID xPubId = createPublishedPublication(xAccountId, "X_THREAD", "5001", "https://x.com/xit/status/5001");
        UUID ytPubId = createPublishedPublication(youtubeAccountId, "YOUTUBE_VIDEO", "yt-it-video",
                "https://youtube.com/watch?v=yt-it-video");

        ApiKeys.withKey(ApiKeys.secretWith("editor"))
                .when().post("/api/v1/publications/" + xPubId + "/metrics/collect")
                .then().statusCode(201)
                .body("source", Matchers.equalTo("API"))
                .body("impressions", Matchers.equalTo(510))
                .body("likes", Matchers.equalTo(15))
                .body("comments", Matchers.equalTo(3))
                .body("reposts", Matchers.equalTo(5))
                .body("saves", Matchers.equalTo(6))
                .body("profileVisits", Matchers.equalTo(5))
                .body("linkClicks", Matchers.equalTo(8));

        ApiKeys.withKey(ApiKeys.secretWith("editor"))
                .when().post("/api/v1/publications/" + ytPubId + "/metrics/collect")
                .then().statusCode(201)
                .body("source", Matchers.equalTo("API"))
                .body("impressions", nullValue())
                .body("videoViews", Matchers.equalTo(3200))
                .body("likes", Matchers.equalTo(95))
                .body("comments", Matchers.equalTo(12))
                .body("reposts", Matchers.equalTo(11))
                .body("follows", Matchers.equalTo(6))
                .body("note", containsString("Impressions"));
    }

    private UUID connectAccount(String network, String code, String externalId) {
        String authUrl = ApiKeys.asAdmin()
                .when().post("/api/v1/accounts/connect/" + network)
                .then().statusCode(200)
                .extract().path("authorizationUrl");
        Map<String, String> query = parseQuery(URI.create(authUrl));

        given()
                .queryParam("code", code)
                .queryParam("state", query.get("state"))
                .redirects().follow(false)
                .when().get("/oauth/callback/" + network)
                .then().statusCode(303);

        String id = ApiKeys.withKey(ApiKeys.secretWith("reader"))
                .queryParam("size", 100)
                .when().get("/api/v1/accounts")
                .then().statusCode(200)
                .extract().path("find { it.externalId == '" + externalId + "' }.id");
        return UUID.fromString(id);
    }

    private UUID createPublishedPublication(UUID accountId, String format, String externalId, String permalink)
            throws Exception {
        UUID pubId = UUID.randomUUID();
        UUID itemId = UUID.randomUUID();
        String network = format.startsWith("YOUTUBE") ? "YOUTUBE" : "X";
        Timestamp now = Timestamp.from(Instant.now());
        try (Connection db = database()) {
            try (PreparedStatement insertPub = db.prepareStatement(
                    "insert into publication (owner_user_id, id, account_id, network, format, status, published_at, external_id, "
                            + "permalink, ai_generated, version, created_at, updated_at) "
                            + "values ((select id from app_user where instance_role = 'INSTANCE_ADMIN' order by created_at, id limit 1), ?, ?, ?, ?, 'PUBLISHED', ?, ?, ?, false, 0, ?, ?)")) {
                insertPub.setObject(1, pubId);
                insertPub.setObject(2, accountId);
                insertPub.setString(3, network);
                insertPub.setString(4, format);
                insertPub.setTimestamp(5, now);
                insertPub.setString(6, externalId);
                insertPub.setString(7, permalink);
                insertPub.setTimestamp(8, now);
                insertPub.setTimestamp(9, now);
                assertEquals(1, insertPub.executeUpdate());
            }
            try (PreparedStatement insertItem = db.prepareStatement(
                    "insert into publication_item (id, publication_id, position, title, text) "
                            + "values (?, ?, 0, ?, ?)")) {
                insertItem.setObject(1, itemId);
                insertItem.setObject(2, pubId);
                insertItem.setString(3, "Metrics IT Title");
                insertItem.setString(4, "Metrics IT Body");
                assertEquals(1, insertItem.executeUpdate());
            }
        }
        return pubId;
    }

    private void deleteAccount(UUID accountId) throws Exception {
        if (accountId == null) {
            return;
        }
        try (Connection db = database()) {
            try (PreparedStatement statement = db.prepareStatement(
                    "delete from x_read_cost where account_id = ?")) {
                statement.setObject(1, accountId);
                statement.executeUpdate();
            }
            try (PreparedStatement statement = db.prepareStatement(
                    "delete from publication where account_id = ?")) {
                statement.setObject(1, accountId);
                statement.executeUpdate();
            }
            try (PreparedStatement statement = db.prepareStatement(
                    "delete from youtube_quota_usage where account_id = ?")) {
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
                    "dev.omatheusmesmo.ahem.support.FakeMetricsPort,dev.omatheusmesmo.ahem.support.FakePublisher,dev.omatheusmesmo.ahem.support.FakeOAuthProvider,dev.omatheusmesmo.ahem.support.FakeNonRefreshableOAuthProvider,dev.omatheusmesmo.ahem.adapter.out.network.linkedin.LinkedInOAuthProvider,dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramOAuthProvider,dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramAccountHealthEnricher,dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramCarouselPublisher",
                    "ahem.networks.x.enabled", "true",
                    "ahem.networks.x.client-id", "fake-x-client",
                    "ahem.networks.x.client-secret", "fake-x-secret",
                    "ahem.networks.youtube.enabled", "true",
                    "ahem.networks.youtube.client-id", "fake-google-client",
                    "ahem.networks.youtube.client-secret", "fake-google-secret",
                    "ahem.networks.youtube.analytics-enabled", "true");
        }
    }
}
