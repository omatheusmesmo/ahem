package dev.omatheusmesmo.ahem.application.oauth;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder;
import com.github.tomakehurst.wiremock.client.WireMock;

import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.OAuthTestResource;
import dev.omatheusmesmo.ahem.support.TestUsers;
import dev.omatheusmesmo.ahem.support.TestUsers.TestUser;
import io.quarkiverse.wiremock.devservice.ConnectWireMock;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;

/**
 * The stubs of {@code graph.facebook.com} sit under {@code /unified}, so a call sent to the Instagram Login host does
 * not match them.
 */
@QuarkusTest
@QuarkusTestResource(OAuthTestResource.class)
@ConnectWireMock(restClient = "instagram-graph")
@TestProfile(InstagramUnifiedLoginTest.UnifiedProfile.class)
class InstagramUnifiedLoginTest {

    private static final String UNIFIED = "/unified/v27.0";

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
    void aConfigurationIdConnectsThroughFacebookLoginForBusiness() {
        String igId = "17841" + UUID.randomUUID();
        stubExchange("unified-token");
        stubAssigned("{\"data\":[{\"id\":\"" + igId + "\",\"username\":\"unified.ig\"}]}");
        stubQuota(igId);

        String authUrl = ApiKeys.asAdmin()
                .when().post("/api/v1/accounts/connect/instagram")
                .then()
                .statusCode(200)
                .extract().path("authorizationUrl");

        assertTrue(authUrl.startsWith("https://www.facebook.com/dialog/oauth?"), authUrl);
        Map<String, String> query = parseQuery(URI.create(authUrl));
        assertTrue("fake-config-id".equals(query.get("config_id")), authUrl);
        assertTrue("fake-ig-client-id".equals(query.get("client_id")), authUrl);
        assertTrue("code".equals(query.get("response_type")), authUrl);
        assertFalse(query.containsKey("scope"), authUrl);

        given()
                .queryParam("code", "unified-code")
                .queryParam("state", query.get("state"))
                .redirects().follow(false)
                .when().get("/oauth/callback/instagram")
                .then()
                .statusCode(303);

        UUID accountId = accountId(igId);
        ApiKeys.withKey(ApiKeys.secretWith("reader"))
                .queryParam("size", 100)
                .when().get("/api/v1/accounts/health")
                .then()
                .statusCode(200)
                .body("find { it.accountId == '" + accountId + "' }.healthStatus", equalTo("HEALTHY"))
                .body("find { it.accountId == '" + accountId + "' }.accessTokenExpiresAt", nullValue())
                .body("find { it.accountId == '" + accountId + "' }.publishingQuotaUsed", equalTo(2))
                .body("find { it.accountId == '" + accountId + "' }.permissionHint",
                        containsString("instagram_content_publish"));
        wiremock.verifyThat(0, getRequestedFor(urlPathEqualTo("/v27.0/me")));
    }

    @Test
    void aPastedTokenThatInstagramLoginRefusesIsOfferedToUnifiedLogin() {
        TestUser user = TestUsers.create("approver");
        String bearer = user.authorize("approver").accessToken();
        String igId = "17841" + UUID.randomUUID();
        stubRefusedByInstagramLogin();
        stubAssigned("{\"data\":[{\"id\":\"" + igId + "\",\"username\":\"unified.ig\"}]}");

        TestUsers.withBearer(bearer)
                .header("X-Ahem-Totp", user.freshCode())
                .contentType("application/json")
                .body(Map.of("token", "made-up-system-user-token"))
                .when().post("/api/v1/accounts/connect/instagram/token")
                .then()
                .statusCode(200)
                .body("externalId", equalTo(igId))
                .body("handle", equalTo("@unified.ig"));
    }

    @Test
    void aTokenThatSharesTwoAccountsConnectsNothing() {
        TestUser user = TestUsers.create("approver");
        String bearer = user.authorize("approver").accessToken();
        stubRefusedByInstagramLogin();
        stubAssigned("{\"data\":[{\"id\":\"1\",\"username\":\"one\"},{\"id\":\"2\",\"username\":\"two\"}]}");

        TestUsers.withBearer(bearer)
                .header("X-Ahem-Totp", user.freshCode())
                .contentType("application/json")
                .body(Map.of("token", "made-up-system-user-token"))
                .when().post("/api/v1/accounts/connect/instagram/token")
                .then()
                .statusCode(422)
                .body("detail", containsString("only one Instagram account"));

        TestUsers.withBearer(bearer).when().get("/api/v1/accounts")
                .then().statusCode(200)
                .body("$", hasSize(0));
    }

    private UUID accountId(String externalId) {
        String raw = ApiKeys.withKey(ApiKeys.secretWith("reader"))
                .queryParam("size", 100)
                .when().get("/api/v1/accounts")
                .then()
                .statusCode(200)
                .extract().path("find { it.externalId == '" + externalId + "' }.id");
        assertNotNull(raw);
        UUID id = UUID.fromString(raw);
        createdAccounts.add(id);
        return id;
    }

    private void stubExchange(String token) {
        wiremock.register(get(urlPathEqualTo(UNIFIED + "/oauth/access_token"))
                .willReturn(json("{\"access_token\":\"" + token + "\",\"token_type\":\"bearer\"}")));
    }

    private void stubAssigned(String body) {
        wiremock.register(get(urlPathEqualTo(UNIFIED + "/me/assigned_instagram_accounts"))
                .willReturn(json(body)));
    }

    private void stubQuota(String igId) {
        wiremock.register(get(urlPathEqualTo(UNIFIED + "/" + igId + "/content_publishing_limit"))
                .willReturn(json("{\"data\":[{\"quota_usage\":2,\"config\":{\"quota_total\":100}}]}")));
    }

    private void stubRefusedByInstagramLogin() {
        wiremock.register(get(urlPathEqualTo("/v27.0/me")).willReturn(aResponse().withStatus(400)));
    }

    private static ResponseDefinitionBuilder json(String body) {
        return aResponse().withStatus(200).withHeader("Content-Type", "application/json").withBody(body);
    }

    private static Map<String, String> parseQuery(URI uri) {
        return Arrays.stream(uri.getRawQuery().split("&"))
                .map(part -> part.split("=", 2))
                .collect(Collectors.toMap(
                        pair -> URLDecoder.decode(pair[0], StandardCharsets.UTF_8),
                        pair -> pair.length == 1 ? "" : URLDecoder.decode(pair[1], StandardCharsets.UTF_8)));
    }

    public static final class UnifiedProfile implements QuarkusTestProfile {

        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of(
                    "ahem.networks.instagram.configuration-id", "fake-config-id",
                    "quarkus.rest-client.instagram-unified.url",
                    "http://localhost:${quarkus.wiremock.devservices.port}/unified",
                    "quarkus.arc.exclude-types",
                    "dev.omatheusmesmo.ahem.support.FakeNonRefreshableOAuthProvider,"
                            + "dev.omatheusmesmo.ahem.support.FakeOAuthProvider,"
                            + "dev.omatheusmesmo.ahem.adapter.out.network.x.XOAuthProvider,"
                            + "dev.omatheusmesmo.ahem.adapter.out.network.x.XPublisher,"
                            + "dev.omatheusmesmo.ahem.adapter.out.network.linkedin.LinkedInOAuthProvider");
        }
    }
}
