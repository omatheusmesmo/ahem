package dev.omatheusmesmo.ahem.application.oauth;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.github.tomakehurst.wiremock.client.WireMock;

import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.OAuthTestResource;
import io.quarkiverse.wiremock.devservice.ConnectWireMock;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;

@QuarkusTest
@QuarkusTestResource(OAuthTestResource.class)
@ConnectWireMock(restClient = "instagram-oauth")
@ConnectWireMock(restClient = "instagram-graph")
@TestProfile(InstagramOAuthConnectTest.InstagramOAuthProfile.class)
class InstagramOAuthConnectTest {

    private static final long LONG_LIVED_SECONDS = 5_184_000L;

    WireMock wiremock;

    private final List<UUID> createdAccounts = new ArrayList<>();

    @BeforeEach
    void resetStubs() {
        wiremock.resetMappings();
        wiremock.resetRequests();
        createdAccounts.clear();
    }

    @AfterEach
    void deleteAccounts() {
        for (UUID id : createdAccounts) {
            ApiKeys.asAdmin().when().delete("/api/v1/accounts/" + id);
        }
    }

    @Test
    void connectStoresLongLivedTokenAndPublishingQuota() {
        String userId = "ig-user-" + UUID.randomUUID();
        stubShortLived("ig-short-lived");
        stubLongLived("ig-long-lived-" + userId, LONG_LIVED_SECONDS);
        stubIdentity(userId, "matheus.ig", "BUSINESS");
        stubPublishingLimit(userId, 3, 100);

        String authUrl = ApiKeys.asAdmin()
                .when().post("/api/v1/accounts/connect/instagram")
                .then()
                .statusCode(200)
                .extract().path("authorizationUrl");

        String decoded = URLDecoder.decode(authUrl, StandardCharsets.UTF_8);
        assertTrue(decoded.startsWith("https://www.instagram.com/oauth/authorize?"));
        assertTrue(decoded.contains("instagram_business_basic"));
        assertTrue(decoded.contains("instagram_business_content_publish"));
        assertTrue(decoded.contains("instagram_business_manage_insights"));
        assertTrue(decoded.contains("enable_fb_login=0"));

        Map<String, String> query = parseQuery(URI.create(authUrl));
        given()
                .queryParam("code", "ig-auth-code")
                .queryParam("state", query.get("state"))
                .redirects().follow(false)
                .when().get("/oauth/callback/instagram")
                .then()
                .statusCode(303);

        String accountIdRaw = ApiKeys.withKey(ApiKeys.secretWith("reader"))
                .queryParam("size", 100)
                .when().get("/api/v1/accounts")
                .then()
                .statusCode(200)
                .body("find { it.externalId == '" + userId + "' }.network", equalTo("instagram"))
                .body("find { it.externalId == '" + userId + "' }.handle", equalTo("@matheus.ig"))
                .extract().path("find { it.externalId == '" + userId + "' }.id");
        assertNotNull(accountIdRaw);
        UUID accountId = UUID.fromString(accountIdRaw);
        createdAccounts.add(accountId);

        String accessExpiryRaw = ApiKeys.withKey(ApiKeys.secretWith("reader"))
                .queryParam("size", 100)
                .when().get("/api/v1/accounts/health")
                .then()
                .statusCode(200)
                .body("find { it.accountId == '" + accountId + "' }.healthStatus", equalTo("HEALTHY"))
                .body("find { it.accountId == '" + accountId + "' }.publishingQuotaUsed", equalTo(3))
                .body("find { it.accountId == '" + accountId + "' }.publishingQuotaLimit", equalTo(100))
                .body("find { it.accountId == '" + accountId + "' }.permissionHint", containsString("28"))
                .extract().path("find { it.accountId == '" + accountId + "' }.accessTokenExpiresAt");
        String refreshExpiryRaw = ApiKeys.withKey(ApiKeys.secretWith("reader"))
                .queryParam("size", 100)
                .when().get("/api/v1/accounts/health")
                .then()
                .extract().path("find { it.accountId == '" + accountId + "' }.refreshTokenExpiresAt");

        assertEquals(accessExpiryRaw, refreshExpiryRaw);
        long secondsUntilExpiry = Duration.between(Instant.now(), Instant.parse(accessExpiryRaw)).getSeconds();
        assertTrue(secondsUntilExpiry > LONG_LIVED_SECONDS - 600, "expiry was " + accessExpiryRaw);
        assertTrue(secondsUntilExpiry < LONG_LIVED_SECONDS + 60, "expiry was " + accessExpiryRaw);
    }

    @Test
    void personalAccountIsRejectedWithAnExplanation() {
        String userId = "ig-personal-" + UUID.randomUUID();
        stubShortLived("ig-short-personal");
        stubLongLived("ig-long-personal", LONG_LIVED_SECONDS);
        stubIdentity(userId, "personal.ig", "PERSONAL");

        String authUrl = ApiKeys.asAdmin()
                .when().post("/api/v1/accounts/connect/instagram")
                .then()
                .statusCode(200)
                .extract().path("authorizationUrl");
        Map<String, String> query = parseQuery(URI.create(authUrl));

        given()
                .queryParam("code", "ig-personal-code")
                .queryParam("state", query.get("state"))
                .when().get("/oauth/callback/instagram")
                .then()
                .statusCode(502)
                .body(containsString("professional"));

        ApiKeys.withKey(ApiKeys.secretWith("reader"))
                .queryParam("size", 100)
                .when().get("/api/v1/accounts")
                .then()
                .statusCode(200)
                .body("find { it.externalId == '" + userId + "' }", equalTo(null));
    }

    private void stubShortLived(String token) {
        wiremock.register(post(urlEqualTo("/oauth/access_token"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"access_token":"%s","user_id":17841400000000000,"permissions":"instagram_business_basic"}
                                """.formatted(token))));
    }

    private void stubLongLived(String token, long expiresIn) {
        wiremock.register(get(urlPathEqualTo("/access_token"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"access_token":"%s","token_type":"bearer","expires_in":%d}
                                """.formatted(token, expiresIn))));
    }

    private void stubIdentity(String userId, String username, String accountType) {
        wiremock.register(get(urlPathEqualTo("/v21.0/me"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"user_id":"%s","username":"%s","account_type":"%s","id":"app-scoped"}
                                """.formatted(userId, username, accountType))));
    }

    private void stubPublishingLimit(String userId, int used, int limit) {
        wiremock.register(get(urlPathEqualTo("/v21.0/" + userId + "/content_publishing_limit"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"data":[{"quota_usage":%d,"config":{"quota_total":%d,"quota_duration":86400}}]}
                                """.formatted(used, limit))));
    }

    public static final class InstagramOAuthProfile implements QuarkusTestProfile {

        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of(
                    "quarkus.arc.exclude-types",
                    "dev.omatheusmesmo.ahem.support.FakeNonRefreshableOAuthProvider,"
                            + "dev.omatheusmesmo.ahem.support.FakeOAuthProvider,"
                            + "dev.omatheusmesmo.ahem.adapter.out.network.x.XOAuthProvider,"
                            + "dev.omatheusmesmo.ahem.adapter.out.network.x.XPublisher,"
                            + "dev.omatheusmesmo.ahem.adapter.out.network.linkedin.LinkedInOAuthProvider");
        }
    }

    private static Map<String, String> parseQuery(URI uri) {
        if (uri.getQuery() == null || uri.getQuery().isBlank()) {
            return Map.of();
        }
        return Arrays.stream(uri.getQuery().split("&"))
                .map(part -> part.split("=", 2))
                .collect(Collectors.toMap(
                        pair -> URLDecoder.decode(pair[0], StandardCharsets.UTF_8),
                        pair -> pair.length == 1 ? "" : URLDecoder.decode(pair[1], StandardCharsets.UTF_8)));
    }
}
