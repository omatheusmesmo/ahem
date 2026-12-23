package dev.omatheusmesmo.ahem.adapter.out.network.linkedin;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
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

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.postgresql.Driver;

import com.github.tomakehurst.wiremock.client.WireMock;

import dev.omatheusmesmo.ahem.application.task.ManualTasks;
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
@ConnectWireMock(restClient = "linkedin-oauth")
@ConnectWireMock(restClient = "linkedin-api")
@TestProfile(LinkedInMetricsIT.PackagedProfile.class)
class LinkedInMetricsIT {

    WireMock wiremock;
    DevServicesContext devServices;

    private UUID accountId;

    @BeforeEach
    void resetWireMock() {
        wiremock.resetMappings();
        wiremock.resetRequests();
    }

    @AfterEach
    void cleanDatabase() throws Exception {
        deleteAccount(accountId);
        accountId = null;
    }

    @Test
    void noScopePathReturnsUnavailableOpensManualTaskAndManualEntryClosesItInPackagedApplication() throws Exception {
        String subject = "li-metrics-it-" + UUID.randomUUID();
        String personUrn = "urn:li:person:" + subject;
        String postUrn = "urn:li:share:5550001";
        String permalink = "https://www.linkedin.com/feed/update/" + postUrn;

        wiremock.register(post(urlPathEqualTo("/oauth/v2/accessToken"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("{\"access_token\":\"li-it-access\",\"expires_in\":5184000,"
                                + "\"scope\":\"openid profile w_member_social\"}")));
        wiremock.register(get(urlPathEqualTo("/v2/userinfo"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("{\"sub\":\"" + subject + "\",\"name\":\"LinkedIn IT\"}")));

        accountId = connectLinkedInAccount(personUrn);
        UUID pubId = createPublishedLinkedInPost(accountId, postUrn, permalink);

        ApiKeys.withKey(ApiKeys.secretWith("editor"))
                .when().post("/api/v1/publications/" + pubId + "/metrics/collect")
                .then().statusCode(201)
                .body("source", equalTo("UNAVAILABLE"))
                .body("note", equalTo(LinkedInMetrics.PERMISSION_NOT_GRANTED));

        wiremock.verify(0, getRequestedFor(urlPathEqualTo("/rest/memberCreatorPostAnalytics")));

        ApiKeys.withKey(ApiKeys.secretWith("reader"))
                .queryParam("status", "OPEN")
                .queryParam("size", 100)
                .when().get("/api/v1/tasks")
                .then().statusCode(200)
                .body("find { it.publicationId == '" + pubId + "' && it.kind == '"
                        + ManualTasks.LINKEDIN_METRICS_KIND + "' }.title",
                        equalTo(ManualTasks.LINKEDIN_METRICS_TITLE))
                .body("find { it.publicationId == '" + pubId + "' && it.kind == '"
                        + ManualTasks.LINKEDIN_METRICS_KIND + "' }.link",
                        equalTo(permalink));

        ApiKeys.withKey(ApiKeys.secretWith("editor"))
                .contentType("application/json")
                .body("{\"hoursAfterPublish\":48,\"impressions\":1200,\"likes\":45,\"comments\":8,\"reposts\":4,\"saves\":12}")
                .when().put("/api/v1/publications/" + pubId + "/metrics/manual")
                .then().statusCode(200)
                .body("source", equalTo("MANUAL"))
                .body("impressions", equalTo(1200));

        ApiKeys.withKey(ApiKeys.secretWith("reader"))
                .queryParam("status", "OPEN")
                .queryParam("size", 100)
                .when().get("/api/v1/tasks")
                .then().statusCode(200)
                .body("publicationId", not(hasItem(pubId.toString())));

        ApiKeys.withKey(ApiKeys.secretWith("reader"))
                .queryParam("status", "DONE")
                .queryParam("size", 100)
                .when().get("/api/v1/tasks")
                .then().statusCode(200)
                .body("find { it.publicationId == '" + pubId + "' && it.kind == '"
                        + ManualTasks.LINKEDIN_METRICS_KIND + "' }.status",
                        equalTo("DONE"));
    }

    private UUID connectLinkedInAccount(String personUrn) {
        String authUrl = ApiKeys.asAdmin()
                .when().post("/api/v1/accounts/connect/linkedin")
                .then().statusCode(200)
                .extract().path("authorizationUrl");
        Map<String, String> query = parseQuery(URI.create(authUrl));

        given()
                .queryParam("code", "li-it-code")
                .queryParam("state", query.get("state"))
                .redirects().follow(false)
                .when().get("/oauth/callback/linkedin")
                .then().statusCode(303);

        String id = ApiKeys.withKey(ApiKeys.secretWith("reader"))
                .queryParam("size", 100)
                .when().get("/api/v1/accounts")
                .then().statusCode(200)
                .extract().path("find { it.externalId == '" + personUrn + "' }.id");
        return UUID.fromString(id);
    }

    private UUID createPublishedLinkedInPost(UUID accId, String externalId, String permalink) throws Exception {
        UUID pubId = UUID.randomUUID();
        UUID itemId = UUID.randomUUID();
        Timestamp now = Timestamp.from(Instant.now());
        try (Connection db = database()) {
            try (PreparedStatement insertPub = db.prepareStatement(
                    "insert into publication (owner_user_id, id, account_id, network, format, status, published_at, external_id, "
                            + "permalink, ai_generated, version, created_at, updated_at) "
                            + "values ((select id from app_user where instance_role = 'INSTANCE_ADMIN' order by created_at, id limit 1), ?, ?, 'LINKEDIN', 'LINKEDIN_DOCUMENT', 'PUBLISHED', ?, ?, ?, false, 0, ?, ?)")) {
                insertPub.setObject(1, pubId);
                insertPub.setObject(2, accId);
                insertPub.setTimestamp(3, now);
                insertPub.setString(4, externalId);
                insertPub.setString(5, permalink);
                insertPub.setTimestamp(6, now);
                insertPub.setTimestamp(7, now);
                assertEquals(1, insertPub.executeUpdate());
            }
            try (PreparedStatement insertItem = db.prepareStatement(
                    "insert into publication_item (id, publication_id, position, title, text) "
                            + "values (?, ?, 0, ?, ?)")) {
                insertItem.setObject(1, itemId);
                insertItem.setObject(2, pubId);
                insertItem.setString(3, "LinkedIn IT Title");
                insertItem.setString(4, "LinkedIn IT Body");
                assertEquals(1, insertItem.executeUpdate());
            }
        }
        return pubId;
    }

    private void deleteAccount(UUID accId) throws Exception {
        if (accId == null) {
            return;
        }
        try (Connection db = database()) {
            try (PreparedStatement statement = db.prepareStatement(
                    "delete from publication where account_id = ?")) {
                statement.setObject(1, accId);
                statement.executeUpdate();
            }
            try (PreparedStatement statement = db.prepareStatement(
                    "delete from credential where account_id = ?")) {
                statement.setObject(1, accId);
                statement.executeUpdate();
            }
            try (PreparedStatement statement = db.prepareStatement(
                    "delete from social_account where id = ?")) {
                statement.setObject(1, accId);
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
                    "dev.omatheusmesmo.ahem.support.FakeMetricsPort,dev.omatheusmesmo.ahem.support.FakePublisher,dev.omatheusmesmo.ahem.support.FakeOAuthProvider,dev.omatheusmesmo.ahem.support.FakeNonRefreshableOAuthProvider,dev.omatheusmesmo.ahem.adapter.out.network.x.XOAuthProvider,dev.omatheusmesmo.ahem.adapter.out.network.x.XPublisher,dev.omatheusmesmo.ahem.adapter.out.network.x.XMetrics,dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramOAuthProvider,dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramAccountHealthEnricher,dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramCarouselPublisher,dev.omatheusmesmo.ahem.adapter.out.network.youtube.YouTubeOAuthProvider,dev.omatheusmesmo.ahem.adapter.out.network.youtube.YouTubePublisher,dev.omatheusmesmo.ahem.adapter.out.network.youtube.YouTubeAccountHealthEnricher,dev.omatheusmesmo.ahem.adapter.out.network.youtube.YouTubeMetrics,dev.omatheusmesmo.ahem.adapter.out.network.youtube.YouTubeMetricsReconfirmationJob",
                    "ahem.networks.linkedin.enabled", "true",
                    "ahem.networks.linkedin.client-id", "fake-li-client",
                    "ahem.networks.linkedin.client-secret", "fake-li-secret");
        }
    }
}
