package dev.omatheusmesmo.ahem.application.oauth;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.containing;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.notNullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.stream.Collectors;

import jakarta.inject.Inject;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;

import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.application.port.CredentialVault;
import dev.omatheusmesmo.ahem.application.port.OAuthPendingRepository;
import dev.omatheusmesmo.ahem.domain.Credential;
import dev.omatheusmesmo.ahem.domain.CredentialKind;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Secret;
import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.OAuthTestResource;
import dev.omatheusmesmo.ahem.support.Owners;
import dev.omatheusmesmo.ahem.support.Rows;
import dev.omatheusmesmo.ahem.support.TestUsers;
import dev.omatheusmesmo.ahem.support.TestUsers.TestUser;
import io.quarkiverse.wiremock.devservice.ConnectWireMock;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
@QuarkusTestResource(OAuthTestResource.class)
@ConnectWireMock(restClient = "fake-oauth")
class OAuthConnectFlowTest {

    WireMock wiremock;

    @Inject
    CredentialVault vault;

    @Inject
    OAuthPendingRepository pendingRepository;

    @Inject
    AccountService accountService;

    @Inject
    NetworkAppService appService;

    private final List<UUID> createdAccounts = new ArrayList<>();

    @BeforeEach
    void resetStubs() {
        wiremock.resetMappings();
        wiremock.resetRequests();
        createdAccounts.clear();
    }

    @AfterEach
    void cleanAccounts() {
        for (UUID id : createdAccounts) {
            Rows.across(() -> accountService.delete(Owners.admin(), id));
        }
    }

    @Test
    void fullConnectFlowStoresEncryptedTokensAndExposesNoSecretInResponsesOrLogs() {
        String accessToken = "x-access-" + UUID.randomUUID();
        String refreshToken = "x-refresh-" + UUID.randomUUID();
        String externalId = "x-ext-" + UUID.randomUUID();
        stubSuccessfulExchange(accessToken, refreshToken, externalId, "@matheus_x", "Matheus");

        LogCapture logs = LogCapture.attach();
        try {
            String authUrl = ApiKeys.asAdmin()
                    .when().post("/api/v1/accounts/connect/x")
                    .then()
                    .statusCode(200)
                    .body("authorizationUrl", containsString("code_challenge_method=S256"))
                    .body("expiresAt", notNullValue())
                    .extract().path("authorizationUrl");

            Map<String, String> query = parseQuery(URI.create(authUrl));
            String state = query.get("state");
            String challenge = query.get("code_challenge");
            assertEquals("http://localhost:8080/oauth/callback/x", query.get("redirect_uri"));

            given()
                    .queryParam("code", "auth-code-1")
                    .queryParam("state", state)
                    .redirects().follow(false)
                    .when().get("/oauth/callback/x")
                    .then()
                    .statusCode(303)
                    .header("Location", org.hamcrest.Matchers.containsString("/ui/accounts"));

            List<LoggedRequest> tokenRequests = wiremock
                    .find(postRequestedFor(urlEqualTo("/oauth/token")));
            assertEquals(1, tokenRequests.size());
            Map<String, String> form = parseForm(tokenRequests.getFirst().getBodyAsString());
            assertEquals(challenge, Pkce.codeChallenge(form.get("code_verifier")));

            String accountIdRaw = ApiKeys.withKey(ApiKeys.secretWith("reader"))
                    .queryParam("size", 100)
                    .when().get("/api/v1/accounts")
                    .then()
                    .statusCode(200)
                    .body("find { it.externalId == '" + externalId + "' }.network", equalTo("x"))
                    .body("find { it.externalId == '" + externalId + "' }.handle", equalTo("@matheus_x"))
                    .body("find { it.externalId == '" + externalId + "' }.status", equalTo("ACTIVE"))
                    .body(not(containsString(accessToken)))
                    .body(not(containsString(refreshToken)))
                    .extract().path("find { it.externalId == '" + externalId + "' }.id");

            UUID accountId = UUID.fromString(accountIdRaw);
            createdAccounts.add(accountId);

            ApiKeys.withKey(ApiKeys.secretWith("reader"))
                    .queryParam("size", 100)
                    .when().get("/api/v1/accounts/health")
                    .then()
                    .statusCode(200)
                    .body("find { it.accountId == '" + accountId + "' }.healthStatus", equalTo("HEALTHY"))
                    .body("find { it.accountId == '" + accountId + "' }.accessTokenExpiresAt", notNullValue())
                    .body("find { it.accountId == '" + accountId + "' }.refreshTokenExpiresAt", notNullValue())
                    .body("find { it.accountId == '" + accountId + "' }.reauthRequiredBy", notNullValue())
                    .body(not(containsString(accessToken)))
                    .body(not(containsString(refreshToken)));

            Credential storedAccess = Rows.across(() -> vault.read(accountId, CredentialKind.ACCESS_TOKEN)).orElseThrow();
            Credential storedRefresh = Rows.across(() -> vault.read(accountId, CredentialKind.REFRESH_TOKEN)).orElseThrow();
            assertEquals(accessToken, storedAccess.secret().reveal());
            assertEquals(refreshToken, storedRefresh.secret().reveal());

            logs.assertDoesNotContain(accessToken);
            logs.assertDoesNotContain(refreshToken);
            logs.assertDoesNotContain("fake-x-client-secret");
        } finally {
            logs.detach();
        }
    }

    @Test
    void unknownStateIsRejectedWithProblem() {
        given()
                .queryParam("code", "abc")
                .queryParam("state", "unknown-" + UUID.randomUUID())
                .when().get("/oauth/callback/x")
                .then()
                .statusCode(400)
                .contentType("application/problem+json")
                .body("title", equalTo("Bad Request"));
    }

    @Test
    void reusedStateIsRejectedWithProblem() {
        String externalId = "x-reuse-" + UUID.randomUUID();
        stubSuccessfulExchange("access-reuse", "refresh-reuse", externalId, "@reuse", "Reuse");

        String authUrl = ApiKeys.asAdmin()
                .when().post("/api/v1/accounts/connect/x")
                .then().statusCode(200)
                .extract().path("authorizationUrl");
        String state = parseQuery(URI.create(authUrl)).get("state");

        given()
                .queryParam("code", "code-1")
                .queryParam("state", state)
                .redirects().follow(false)
                .when().get("/oauth/callback/x")
                .then().statusCode(303);

        String idRaw = ApiKeys.asAdmin()
                .queryParam("size", 100)
                .when().get("/api/v1/accounts")
                .then().statusCode(200)
                .extract().path("find { it.externalId == '" + externalId + "' }.id");
        createdAccounts.add(UUID.fromString(idRaw));

        given()
                .queryParam("code", "code-1")
                .queryParam("state", state)
                .when().get("/oauth/callback/x")
                .then()
                .statusCode(400)
                .contentType("application/problem+json");
    }

    @Test
    void expiredStateIsRejectedWithProblem() {
        String state = "expired-" + UUID.randomUUID();
        Instant past = Instant.now().minusSeconds(120);
        Rows.across(() -> pendingRepository.save(new OAuthPending(state, Owners.admin(), Network.X, "verifier-1",
                URI.create("http://localhost:8080/oauth/callback/x"), past.minusSeconds(600), past)));

        given()
                .queryParam("code", "code-1")
                .queryParam("state", state)
                .when().get("/oauth/callback/x")
                .then()
                .statusCode(400)
                .contentType("application/problem+json")
                .body("detail", containsString("expired"));

        given()
                .queryParam("code", "code-1")
                .queryParam("state", state)
                .when().get("/oauth/callback/x")
                .then()
                .statusCode(400)
                .contentType("application/problem+json");
    }

    @Test
    void providerErrorOnExchangeReturnsBadGatewayConsumesStateAndLeaksNoSecrets() {
        wiremock.register(post(urlEqualTo("/oauth/token"))
                .willReturn(aResponse().withStatus(500).withBody("{\"error\":\"server_error\"}")));

        String authUrl = ApiKeys.asAdmin()
                .when().post("/api/v1/accounts/connect/x")
                .then().statusCode(200)
                .extract().path("authorizationUrl");
        String state = parseQuery(URI.create(authUrl)).get("state");
        String authCode = "secret-code-" + UUID.randomUUID();

        LogCapture logs = LogCapture.attach();
        try {
            given()
                    .queryParam("code", authCode)
                    .queryParam("state", state)
                    .when().get("/oauth/callback/x")
                    .then()
                    .statusCode(502)
                    .contentType("application/problem+json")
                    .body(not(containsString(authCode)))
                    .body(not(containsString("fake-x-client-secret")));

            logs.assertDoesNotContain(authCode);
            logs.assertDoesNotContain("fake-x-client-secret");
        } finally {
            logs.detach();
        }

        given()
                .queryParam("code", authCode)
                .queryParam("state", state)
                .when().get("/oauth/callback/x")
                .then()
                .statusCode(400)
                .contentType("application/problem+json");
    }

    @Test
    void reconnectingExistingAccountUpdatesItWithoutCreatingADuplicate() {
        String externalId = "x-dup-" + UUID.randomUUID();
        stubSuccessfulExchange("access-first", "refresh-first", externalId, "@before", "Before");
        String firstUrl = ApiKeys.asAdmin().when().post("/api/v1/accounts/connect/x")
                .then().statusCode(200).extract().path("authorizationUrl");
        given().queryParam("code", "c1").queryParam("state", parseQuery(URI.create(firstUrl)).get("state"))
                .redirects().follow(false)
                .when().get("/oauth/callback/x").then().statusCode(303);

        String accountIdRaw = ApiKeys.asAdmin().queryParam("size", 100).when().get("/api/v1/accounts")
                .then().statusCode(200)
                .extract().path("find { it.externalId == '" + externalId + "' }.id");
        UUID accountId = UUID.fromString(accountIdRaw);
        createdAccounts.add(accountId);

        wiremock.resetMappings();
        wiremock.resetRequests();
        stubSuccessfulExchange("access-second", "refresh-second", externalId, "@after", "After");
        String secondUrl = ApiKeys.asAdmin().when().post("/api/v1/accounts/connect/x")
                .then().statusCode(200).extract().path("authorizationUrl");
        given().queryParam("code", "c2").queryParam("state", parseQuery(URI.create(secondUrl)).get("state"))
                .redirects().follow(false)
                .when().get("/oauth/callback/x").then().statusCode(303);

        long matchingCount = Rows.across(() -> accountService.list(Owners.admin(), PageRequest.first(100))).stream()
                .filter(a -> a.externalId().equals(externalId))
                .count();
        assertEquals(1, matchingCount);
        assertEquals("@after", Rows.across(() -> accountService.findById(Owners.admin(), accountId)).orElseThrow().handle());
        assertEquals("access-second",
                Rows.across(() -> vault.read(accountId, CredentialKind.ACCESS_TOKEN)).orElseThrow().secret().reveal());
        assertEquals("refresh-second",
                Rows.across(() -> vault.read(accountId, CredentialKind.REFRESH_TOKEN)).orElseThrow().secret().reveal());
    }

    @Test
    void deletingAccountRemovesItsCredentialsToo() {
        String externalId = "x-del-" + UUID.randomUUID();
        stubSuccessfulExchange("access-del", "refresh-del", externalId, "@delete_me", "Delete Me");

        String authUrl = ApiKeys.asAdmin().when().post("/api/v1/accounts/connect/x")
                .then().statusCode(200).extract().path("authorizationUrl");
        given().queryParam("code", "c1").queryParam("state", parseQuery(URI.create(authUrl)).get("state"))
                .redirects().follow(false)
                .when().get("/oauth/callback/x").then().statusCode(303);

        UUID accountId = UUID.fromString(ApiKeys.asAdmin().queryParam("size", 100).when().get("/api/v1/accounts")
                .then().statusCode(200)
                .extract().path("find { it.externalId == '" + externalId + "' }.id"));
        assertNotNull(Rows.across(() -> vault.read(accountId, CredentialKind.ACCESS_TOKEN)).orElse(null));

        ApiKeys.asAdmin().when().delete("/api/v1/accounts/" + accountId)
                .then().statusCode(204);

        ApiKeys.asAdmin().when().get("/api/v1/accounts/" + accountId)
                .then().statusCode(404);
        assertTrue(Rows.across(() -> vault.read(accountId, CredentialKind.ACCESS_TOKEN)).isEmpty());
        assertTrue(Rows.across(() -> vault.read(accountId, CredentialKind.REFRESH_TOKEN)).isEmpty());
    }

    @Test
    void anotherSignedInUserCannotFinishTheFlow() {
        stubSuccessfulExchange("access-stolen", "refresh-stolen", "x-stolen-" + UUID.randomUUID(), "@x", "X");
        TestUser other = TestUsers.create("approver");
        String authUrl = ApiKeys.asAdmin().when().post("/api/v1/accounts/connect/x")
                .then().statusCode(200).extract().path("authorizationUrl");
        String state = parseQuery(URI.create(authUrl)).get("state");

        given().cookie(TestUsers.SESSION_COOKIE, other.signIn())
                .queryParam("code", "c1").queryParam("state", state)
                .redirects().follow(false)
                .when().get("/oauth/callback/x")
                .then().statusCode(400).body("detail", containsString("another user"));

        assertEquals(0, wiremock.find(postRequestedFor(urlEqualTo("/oauth/token"))).size());
    }

    @Test
    void aCallbackFromAnotherSiteIsContinuedOnThisSite() {
        String state = "cross-state-" + UUID.randomUUID();
        Rows.across(() -> pendingRepository.save(new OAuthPending(state, Owners.admin(), Network.X, "verifier-1",
                URI.create("http://localhost:8080/oauth/callback/x"), Instant.now(),
                Instant.now().plusSeconds(600))));

        given().header("Sec-Fetch-Site", "cross-site").queryParam("code", "a\"b<c>").queryParam("state", state)
                .redirects().follow(false)
                .when().get("/oauth/callback/x")
                .then().statusCode(200)
                .body(containsString("http-equiv=\"refresh\""))
                .body(containsString("?continued=1&amp;code=a%22b%3Cc%3E&amp;state=" + state))
                .body(not(containsString("<c>")));
    }

    @Test
    void theFlowOfAnotherRoleThanAdministratorNeverFinishesAnonymously() {
        String state = "anonymous-state-" + UUID.randomUUID();
        Rows.across(
                () -> pendingRepository.save(new OAuthPending(state, TestUsers.create("approver").id(), Network.X, "verifier-1",
                        URI.create("http://localhost:8080/oauth/callback/x"), Instant.now(),
                        Instant.now().plusSeconds(600))));

        given().queryParam("code", "c1").queryParam("state", state).queryParam("continued", "1")
                .redirects().follow(false)
                .when().get("/oauth/callback/x")
                .then().statusCode(400).body("detail", containsString("another user"));
    }

    @Test
    void theAccountGoesToTheUserWhoStartedTheFlowAndFinishedItSignedIn() {
        String externalId = "x-own-" + UUID.randomUUID();
        stubSuccessfulExchange("access-own", "refresh-own", externalId, "@own", "Own");
        TestUser user = TestUsers.create("approver");
        UUID appId = Rows.across(() -> appService.save(user.id(), Network.X, "own-client-id", Secret.of("made-up-own-secret")))
                .id();
        String state = "user-state-" + UUID.randomUUID();
        Rows.across(() -> pendingRepository.save(new OAuthPending(state, user.id(), Network.X, "verifier-1",
                URI.create("http://localhost:8080/oauth/callback/x"), Instant.now(),
                Instant.now().plusSeconds(600), appId)));

        given().queryParam("code", "c1").queryParam("state", state).redirects().follow(false)
                .when().get("/oauth/callback/x")
                .then().statusCode(200).body(containsString("continued=1"));
        given().cookie(TestUsers.SESSION_COOKIE, user.signIn())
                .queryParam("code", "c1").queryParam("state", state).queryParam("continued", "1")
                .redirects().follow(false)
                .when().get("/oauth/callback/x")
                .then().statusCode(303);

        assertTrue(Rows.across(() -> accountService.list(user.id(), PageRequest.first(100))).stream()
                .anyMatch(account -> account.externalId().equals(externalId)));
        assertFalse(Rows.across(() -> accountService.list(Owners.admin(), PageRequest.first(100))).stream()
                .anyMatch(account -> account.externalId().equals(externalId)));
    }

    @Test
    void unconfiguredNetworkReturnsProblemNamingMissingKeys() {
        ApiKeys.asAdmin()
                .when().post("/api/v1/accounts/connect/linkedin")
                .then()
                .statusCode(422)
                .contentType("application/problem+json")
                .body("detail", containsString("ahem.networks.linkedin.enabled=true"))
                .body("detail", containsString("ahem.networks.linkedin.client-id"))
                .body("detail", containsString("ahem.networks.linkedin.client-secret"));
    }

    private void stubSuccessfulExchange(
            String accessToken,
            String refreshToken,
            String externalId,
            String handle,
            String displayName) {
        wiremock.register(post(urlEqualTo("/oauth/token"))
                .withRequestBody(containing("grant_type=authorization_code"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"access_token":"%s","expires_in":3600,"refresh_token":"%s","refresh_token_expires_in":2592000}
                                """.formatted(accessToken, refreshToken))));
        wiremock.register(get(urlEqualTo("/me"))
                .withHeader("Authorization", WireMock.equalTo("Bearer " + accessToken))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"id":"%s","handle":"%s","display_name":"%s"}
                                """.formatted(externalId, handle, displayName))));
    }

    private static Map<String, String> parseQuery(URI uri) {
        return parseForm(uri.getRawQuery());
    }

    private static Map<String, String> parseForm(String raw) {
        return Arrays.stream(raw.split("&"))
                .map(pair -> pair.split("=", 2))
                .collect(Collectors.toMap(
                        parts -> decode(parts[0]),
                        parts -> parts.length > 1 ? decode(parts[1]) : "",
                        (left, right) -> right));
    }

    private static String decode(String value) {
        return URLDecoder.decode(value, StandardCharsets.UTF_8);
    }

    private static final class LogCapture extends Handler {

        private final List<String> messages = new ArrayList<>();
        private final Logger root = Logger.getLogger("dev.omatheusmesmo.ahem");

        static LogCapture attach() {
            LogCapture capture = new LogCapture();
            capture.root.addHandler(capture);
            return capture;
        }

        @Override
        public void publish(LogRecord record) {
            if (record != null && record.getMessage() != null) {
                messages.add(record.getMessage());
            }
        }

        @Override
        public void flush() {
        }

        @Override
        public void close() {
        }

        void detach() {
            root.removeHandler(this);
        }

        void assertDoesNotContain(String secret) {
            for (String line : messages) {
                assertFalse(line.contains(secret), "A log line exposed a secret");
            }
        }
    }
}
