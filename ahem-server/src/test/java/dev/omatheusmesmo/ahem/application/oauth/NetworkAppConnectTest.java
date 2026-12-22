package dev.omatheusmesmo.ahem.application.oauth;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.containing;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static dev.omatheusmesmo.ahem.support.TestUsers.SESSION_COOKIE;
import static dev.omatheusmesmo.ahem.support.TestUsers.withBearer;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;

import jakarta.inject.Inject;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.github.tomakehurst.wiremock.client.WireMock;

import dev.omatheusmesmo.ahem.application.port.CredentialVault;
import dev.omatheusmesmo.ahem.application.port.NetworkAppRepository;
import dev.omatheusmesmo.ahem.domain.CredentialKind;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.NetworkApp;
import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.OAuthTestResource;
import dev.omatheusmesmo.ahem.support.Rows;
import dev.omatheusmesmo.ahem.support.TestUsers;
import dev.omatheusmesmo.ahem.support.TestUsers.TestUser;
import io.quarkiverse.wiremock.devservice.ConnectWireMock;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
@QuarkusTestResource(OAuthTestResource.class)
@ConnectWireMock(restClient = "fake-oauth")
class NetworkAppConnectTest {

    private static final String APP_PATH = "/api/v1/me/network-apps/x";

    WireMock wiremock;

    @Inject
    NetworkAppRepository apps;

    @Inject
    NetworkAppService appService;

    @Inject
    TokenRefreshService refreshService;

    @Inject
    CredentialVault vault;

    @BeforeEach
    void resetStubs() {
        wiremock.resetMappings();
        wiremock.resetRequests();
    }

    @Test
    void aUserConnectsThroughTheirOwnAppWhichStaysWhileTheAccountUsesIt() {
        TestUser user = TestUsers.create("approver");
        String token = user.authorize("approver").accessToken();
        String clientId = "own-x-" + UUID.randomUUID();
        String clientSecret = "made-up-own-client-secret";
        String externalId = "x-own-" + UUID.randomUUID();

        withBearer(token).when().post("/api/v1/accounts/connect/x").then().statusCode(422)
                .body("detail", containsString(APP_PATH));

        saveApp(user, token, clientId, clientSecret, 200);
        NetworkApp app = Rows.across(() -> apps.findByNetwork(user.id(), Network.X)).orElseThrow();
        byte[] stored = Rows.across(() -> apps.findSecret(user.id(), app.id())).orElseThrow().ciphertext();
        assertFalse(new String(stored, StandardCharsets.ISO_8859_1).contains(clientSecret));
        assertEquals(0, Rows.across(() -> appService.countNeedingReencryption(null)));

        stubExchange(externalId);
        connect(user, token, clientId);
        wiremock.verifyThat(postRequestedFor(urlEqualTo("/oauth/token"))
                .withRequestBody(containing("client_secret=" + clientSecret)));
        String accountId = withBearer(token).when().get("/api/v1/accounts?size=100")
                .then().statusCode(200)
                .extract().path("find { it.externalId == '" + externalId + "' }.id");

        TestUser other = TestUsers.create("approver");
        String otherToken = other.authorize("approver").accessToken();
        saveApp(other, otherToken, "other-" + clientId, "made-up-other-client-secret", 200);
        connect(other, otherToken, "other-" + clientId);
        String otherAccountId = withBearer(otherToken).when().get("/api/v1/accounts?size=100")
                .then().statusCode(200)
                .extract().path("find { it.externalId == '" + externalId + "' }.id");
        wiremock.resetRequests();
        refreshService.refreshExpiringTokens();
        wiremock.verifyThat(postRequestedFor(urlEqualTo("/oauth/token"))
                .withRequestBody(containing("grant_type=refresh_token"))
                .withRequestBody(containing("client_secret=" + clientSecret)));
        wiremock.verifyThat(postRequestedFor(urlEqualTo("/oauth/token"))
                .withRequestBody(containing("client_secret=made-up-other-client-secret")));

        saveApp(user, token, clientId + "-changed", clientSecret, 409);
        withBearer(token).header("X-Ahem-Totp", user.freshCode()).when().delete(APP_PATH)
                .then().statusCode(409)
                .contentType("application/problem+json");

        withBearer(token).header("X-Ahem-Totp", user.freshCode()).when().delete("/api/v1/accounts/" + accountId).then()
                .statusCode(204);
        withBearer(token).header("X-Ahem-Totp", user.freshCode()).when().delete(APP_PATH)
                .then().statusCode(204);

        withBearer(otherToken).when().get("/api/v1/accounts/" + otherAccountId)
                .then().statusCode(200);
        assertTrue(Rows.across(() -> vault.read(UUID.fromString(otherAccountId), CredentialKind.ACCESS_TOKEN)).isPresent());
        withBearer(token).when().get("/api/v1/accounts/" + otherAccountId)
                .then().statusCode(404);
    }

    @Test
    void theAccountLimitRefusesANewConnectionBeforeAndAfterTheNetwork() {
        TestUser user = TestUsers.create("approver");
        String token = user.authorize("approver").accessToken();
        String clientId = "own-x-" + UUID.randomUUID();
        saveApp(user, token, clientId, "made-up-own-client-secret", 200);
        stubExchange("x-limit-" + UUID.randomUUID());
        String state = stateOf(withBearer(token).when().post("/api/v1/accounts/connect/x")
                .then().statusCode(200).extract().path("authorizationUrl"));
        setAccountLimit(user, 0);

        withBearer(token).when().post("/api/v1/accounts/connect/x").then().statusCode(409)
                .contentType("application/problem+json");
        given().cookie(SESSION_COOKIE, user.signIn())
                .queryParam("code", "code-own")
                .queryParam("state", state)
                .redirects().follow(false)
                .when().get("/oauth/callback/x")
                .then().statusCode(303).header("Location", containsString("/ui/accounts?flash="));
        withBearer(token).when().get("/api/v1/accounts").then().statusCode(200).body("$", hasSize(0));
    }

    private static void setAccountLimit(TestUser user, int accounts) {
        ApiKeys.asAdmin().contentType("application/json").body(Map.of("accounts", accounts))
                .when().put("/api/v1/admin/users/" + user.id() + "/limits")
                .then().statusCode(200);
    }

    private static void connect(TestUser user, String token, String clientId) {
        String authorizationUrl = withBearer(token).when().post("/api/v1/accounts/connect/x")
                .then().statusCode(200)
                .body("authorizationUrl", containsString(clientId))
                .extract().path("authorizationUrl");
        given().cookie(SESSION_COOKIE, user.signIn())
                .queryParam("code", "code-own")
                .queryParam("state", stateOf(authorizationUrl))
                .redirects().follow(false)
                .when().get("/oauth/callback/x")
                .then().statusCode(303);
    }

    private static void saveApp(TestUser user, String token, String clientId, String clientSecret, int status) {
        withBearer(token).header("X-Ahem-Totp", user.freshCode())
                .contentType("application/json")
                .body(Map.of("clientId", clientId, "clientSecret", clientSecret))
                .when().put(APP_PATH)
                .then().statusCode(status);
    }

    private static String stateOf(String authorizationUrl) {
        String query = URI.create(authorizationUrl).getRawQuery();
        for (String pair : query.split("&")) {
            if (pair.startsWith("state=")) {
                return pair.substring("state=".length());
            }
        }
        throw new AssertionError("No state in the authorization URL");
    }

    private void stubExchange(String externalId) {
        wiremock.register(post(urlEqualTo("/oauth/token"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("{\"access_token\":\"own-access\",\"expires_in\":1,"
                                + "\"refresh_token\":\"own-refresh\"}")));
        wiremock.register(get(urlEqualTo("/me"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("{\"id\":\"" + externalId + "\",\"handle\":\"@own\",\"display_name\":\"Own\"}")));
    }
}
