package dev.omatheusmesmo.ahem.adapter.out.network.linkedin;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.put;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.is;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.net.URI;
import java.net.URLDecoder;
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
@ConnectWireMock(restClient = "linkedin-oauth")
@ConnectWireMock(restClient = "linkedin-api")
@TestProfile(LinkedInPostPublisherIT.SchedulingProfile.class)
class LinkedInPostPublisherIT {

    WireMock wiremock;
    DevServicesContext devServices;

    private final List<UUID> mediaIds = new ArrayList<>();
    private UUID accountId;

    @BeforeEach
    void resetWireMock() {
        wiremock.resetMappings();
        wiremock.resetRequests();
    }

    @AfterEach
    void cleanDatabase() throws Exception {
        if (accountId != null) {
            try (Connection db = database()) {
                for (String sql : List.of("delete from publication where account_id = ?",
                        "delete from credential where account_id = ?", "delete from social_account where id = ?")) {
                    try (PreparedStatement statement = db.prepareStatement(sql)) {
                        statement.setObject(1, accountId);
                        statement.executeUpdate();
                    }
                }
            }
        }
        for (UUID mediaId : mediaIds) {
            ApiKeys.withKey(ApiKeys.secretWith("editor")).when().delete("/api/v1/media/" + mediaId);
        }
    }

    @Test
    void publishesTextAndImagePostsInPackagedApplication() throws Exception {
        String subject = "li-post-it-" + UUID.randomUUID();
        accountId = connectAccount(subject);
        UUID image = uploadImage();
        wiremock.register(post(urlPathEqualTo("/rest/images"))
                .withQueryParam("action", equalTo("initializeUpload"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("{\"value\":{\"uploadUrl\":\"https://api.linkedin.com/upload/it-image\","
                                + "\"image\":\"urn:li:image:it\"}}")));
        wiremock.register(put(urlPathEqualTo("/upload/it-image")).willReturn(aResponse().withStatus(201)));
        wiremock.register(post(urlPathEqualTo("/rest/posts"))
                .willReturn(aResponse().withStatus(201).withHeader("x-restli-id", "urn:li:share:13579")));

        publish("Native text post " + subject, List.of());
        publish("Native image post " + subject, List.of(Map.of(
                "mediaAssetId", image, "position", 0, "role", "PRIMARY", "altText", "Native alt text")));

        wiremock.verify(2, postRequestedFor(urlPathEqualTo("/rest/posts")));
        wiremock.verify(1, postRequestedFor(urlPathEqualTo("/rest/posts"))
                .withRequestBody(matchingJsonPath("$.content.media.id", equalTo("urn:li:image:it")))
                .withRequestBody(matchingJsonPath("$.content.media.altText", equalTo("Native alt text"))));
    }

    private void publish(String text, List<Map<String, Object>> media) throws Exception {
        String id = ApiKeys.withKey(ApiKeys.secretWith("editor"))
                .contentType(ContentType.JSON)
                .body(Map.of(
                        "accountId", accountId,
                        "format", "LINKEDIN_POST",
                        "items", List.of(Map.of("position", 0, "text", text, "media", media))))
                .when().post("/api/v1/publications")
                .then().statusCode(201)
                .extract().path("id");
        ApiKeys.withKey(ApiKeys.secretWith("editor"))
                .contentType(ContentType.JSON)
                .body(Map.of("scheduledAt", Instant.now().plus(Duration.ofHours(1)).toString()))
                .when().post("/api/v1/publications/" + id + "/schedule")
                .then().statusCode(200);
        ApiKeys.withKey(ApiKeys.secretWith("approver"))
                .when().post(Versions.approvePath(id))
                .then().statusCode(200);
        makeDue(UUID.fromString(id));
        awaitFinished(id);
        ApiKeys.withKey(ApiKeys.secretWith("reader"))
                .when().get("/api/v1/publications/" + id)
                .then().statusCode(200)
                .body("status", is("PUBLISHED"))
                .body("externalId", is("urn:li:share:13579"));
    }

    private UUID connectAccount(String subject) {
        wiremock.register(post(urlPathEqualTo("/oauth/v2/accessToken"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("{\"access_token\":\"li-it-access\",\"expires_in\":5184000,"
                                + "\"scope\":\"openid profile w_member_social\"}")));
        wiremock.register(get(urlPathEqualTo("/v2/userinfo"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("{\"sub\":\"" + subject + "\",\"name\":\"LinkedIn IT\"}")));
        String authUrl = ApiKeys.asAdmin()
                .when().post("/api/v1/accounts/connect/linkedin")
                .then().statusCode(200)
                .extract().path("authorizationUrl");
        given()
                .queryParam("code", "li-it-code")
                .queryParam("state", parseQuery(URI.create(authUrl)).get("state"))
                .redirects().follow(false)
                .when().get("/oauth/callback/linkedin")
                .then().statusCode(303);
        String id = ApiKeys.withKey(ApiKeys.secretWith("reader"))
                .queryParam("size", 100)
                .when().get("/api/v1/accounts")
                .then().statusCode(200)
                .extract().path("find { it.externalId == 'urn:li:person:" + subject + "' }.id");
        return UUID.fromString(id);
    }

    private UUID uploadImage() {
        byte[] image = MediaFixtures.png(64, 64, UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8));
        UUID id = UUID.fromString(ApiKeys.withKey(ApiKeys.secretWith("editor"))
                .multiPart("file", "post.png", image, "image/png")
                .when().post("/api/v1/media")
                .then().statusCode(201)
                .extract().path("id"));
        mediaIds.add(id);
        return id;
    }

    private void makeDue(UUID id) throws Exception {
        try (Connection db = database();
                PreparedStatement update = db.prepareStatement("update publication set scheduled_at = ? where id = ?")) {
            update.setTimestamp(1, Timestamp.from(Instant.now().minusSeconds(1)));
            update.setObject(2, id);
            assertEquals(1, update.executeUpdate());
        }
    }

    private void awaitFinished(String id) throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(45).toNanos();
        while (System.nanoTime() < deadline) {
            String status = ApiKeys.withKey(ApiKeys.secretWith("reader"))
                    .when().get("/api/v1/publications/" + id)
                    .then().statusCode(200)
                    .extract().path("status");
            if ("PUBLISHED".equals(status) || "FAILED".equals(status) || "NEEDS_ATTENTION".equals(status)) {
                return;
            }
            Thread.sleep(100);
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

    /**
     * Publishing in the packaged application needs the scheduler, which {@link OAuthTestResource} turns
     * off for every other LinkedIn test.
     */
    public static final class SchedulingProfile implements QuarkusTestProfile {

        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of(
                    "quarkus.scheduler.enabled", "true",
                    "ahem.scheduler.poll-interval", "200ms",
                    "ahem.networks.linkedin.enabled", "true",
                    "ahem.networks.linkedin.client-id", "fake-li-client",
                    "ahem.networks.linkedin.client-secret", "fake-li-secret");
        }
    }
}
