package dev.omatheusmesmo.ahem.adapter.in.security;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.net.URL;
import java.security.KeyPair;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;

import com.github.tomakehurst.wiremock.WireMockServer;

import dev.omatheusmesmo.ahem.support.InjectProxyIssuer;
import dev.omatheusmesmo.ahem.support.ProxyIssuerResource;
import dev.omatheusmesmo.ahem.support.ProxyTokens;
import dev.omatheusmesmo.ahem.support.SecurityTestResource;
import dev.omatheusmesmo.ahem.support.TestUsers;
import dev.omatheusmesmo.ahem.support.TestUsers.TestUser;
import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import io.restassured.RestAssured;
import io.restassured.builder.RequestSpecBuilder;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;

/**
 * The tests run in order: the first one needs a server that has never fetched a key, and the key rotation ones count
 * the downloads that follow.
 */
@QuarkusTest
@TestProfile(ProxyAssertionTest.Profile.class)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class ProxyAssertionTest {

    private static final String HEADER = "Cf-Access-Jwt-Assertion";
    private static final String CHECK = "Proxy assertion keys";
    private static final String SESSION_COOKIE = "ahem-session";
    private static final KeyPair FIRST = ProxyTokens.newKeyPair();
    private static final KeyPair SECOND = ProxyTokens.newKeyPair();
    private static final Duration PAST_REFRESH_INTERVAL = Duration.ofMillis(3_500);

    @InjectProxyIssuer
    WireMockServer issuer;

    @TestHTTPResource(value = "/health/ready", management = true)
    URL readiness;

    public static final class Profile implements QuarkusTestProfile {

        @Override
        public List<TestResourceEntry> testResources() {
            return List.of(new TestResourceEntry(ProxyIssuerResource.class));
        }
    }

    @Test
    @Order(1)
    void protectedPathsAreRefusedAndReadinessIsDownWhileNoKeyWasEverFetched() {
        String token = owner(FIRST, "first");

        withAssertion(token).when().get("/ui/login")
                .then()
                .statusCode(503)
                .header("Retry-After", "30")
                .body(containsString("cannot verify requests"));
        apiWithKey(token).when().get("/api/v1/info")
                .then()
                .statusCode(503)
                .contentType("application/problem+json")
                .body("status", equalTo(503))
                .body("type", equalTo("urn:ahem:problem:proxy-assertion-unavailable"))
                .body("errorId", notNullValue());
        given().when().get(readiness)
                .then()
                .statusCode(503)
                .body("checks.find { it.name == '" + CHECK + "' }.status", equalTo("DOWN"));
    }

    @Test
    @Order(2)
    void readinessRecoversOnceTheKeysCanBeFetched() {
        publish(ProxyTokens.jwk(FIRST, "first"));

        Instant deadline = Instant.now().plusSeconds(30);
        Response response = given().when().get(readiness);
        while (response.statusCode() != 200 && Instant.now().isBefore(deadline)) {
            pause(Duration.ofMillis(500));
            response = given().when().get(readiness);
        }

        response.then()
                .statusCode(200)
                .body("checks.find { it.name == '" + CHECK + "' }.status", equalTo("UP"));
    }

    @Test
    @Order(3)
    void aValidAssertionReachesTheSignInPageAndTheApi() {
        String token = owner(FIRST, "first");

        withAssertion(token).when().get("/ui/login")
                .then()
                .statusCode(200)
                .body(containsString("j_security_check"));
        apiWithKey(token).when().get("/api/v1/info")
                .then()
                .statusCode(200);
    }

    @Test
    @Order(4)
    void aMissingAssertionIsRefusedBeforeAnyCredentialIsRead() {
        given().redirects().follow(false).when().get("/ui/login")
                .then()
                .statusCode(403)
                .contentType(containsString("text/html"))
                .body(containsString("identity-aware proxy"));
        given().redirects().follow(false).when().get("/oauth/authorize")
                .then()
                .statusCode(403)
                .contentType(containsString("text/html"));
        given().redirects().follow(false)
                .formParam("j_username", SecurityTestResource.ADMIN_USERNAME)
                .formParam("j_password", SecurityTestResource.ADMIN_PASSWORD)
                .when().post("/ui/j_security_check")
                .then()
                .statusCode(403)
                .header("Set-Cookie", nullValue());
        given().header("Authorization", "Bearer " + SecurityTestResource.ADMIN_KEY)
                .when().get("/api/v1/info")
                .then()
                .statusCode(403)
                .contentType("application/problem+json")
                .header("WWW-Authenticate", nullValue())
                .body("status", equalTo(403))
                .body("instance", equalTo("/api/v1/info"));
        given().when().get("/mcp/anything")
                .then()
                .statusCode(403);
    }

    @Test
    @Order(5)
    void anAssertionThatDoesNotVerifyIsRefused() {
        Map<String, Object> wrongAudience = ProxyTokens.claims(ProxyIssuerResource.OWNER_EMAIL);
        wrongAudience.put("aud", new String[] { "another-application" });
        Map<String, Object> wrongIssuer = ProxyTokens.claims(ProxyIssuerResource.OWNER_EMAIL);
        wrongIssuer.put("iss", "https://other.cloudflareaccess.com");
        Map<String, Object> expired = ProxyTokens.claims(ProxyIssuerResource.OWNER_EMAIL);
        expired.put("exp", Instant.now().getEpochSecond() - 3_600);
        Map<String, Object> early = ProxyTokens.claims(ProxyIssuerResource.OWNER_EMAIL);
        early.put("nbf", Instant.now().getEpochSecond() + 3_600);
        Map<String, Object> claims = ProxyTokens.claims(ProxyIssuerResource.OWNER_EMAIL);
        List<String> refused = List.of(
                ProxyTokens.signed(FIRST, "first", wrongAudience),
                ProxyTokens.signed(FIRST, "first", wrongIssuer),
                ProxyTokens.signed(FIRST, "first", expired),
                ProxyTokens.signed(FIRST, "first", early),
                ProxyTokens.signed(SECOND, "first", claims),
                ProxyTokens.unsigned("first", claims),
                ProxyTokens.hmacWithPublicKey(FIRST, "first", claims),
                "not-a-token",
                "a.b.c");

        refused.forEach(token -> apiWithKey(token).when().get("/api/v1/info")
                .then()
                .statusCode(403));
    }

    @Test
    @Order(6)
    void aServiceTokenNeedsOnlyAValidAssertionAndTheApiKeyDecidesTheRest() {
        String token = ProxyTokens.signed(FIRST, "first", ProxyTokens.serviceTokenClaims());

        apiWithKey(token).when().get("/api/v1/info")
                .then()
                .statusCode(200);
        withAssertion(token).when().get("/api/v1/info")
                .then()
                .statusCode(401);
    }

    @Test
    @Order(7)
    void theOwnerSignsInAndTheProxyIdentityIsAudited() {
        String token = owner(FIRST, "first");
        withAssertion(token)
                .formParam("j_username", SecurityTestResource.ADMIN_USERNAME)
                .formParam("j_password", "not-the-password")
                .when().post("/ui/j_security_check")
                .then()
                .statusCode(302)
                .header("Location", endsWith("/ui/login?error=1"));

        String mixedCase = ProxyTokens.signed(FIRST, "first", ProxyTokens.claims("Owner@Example.com"));
        Response response = signIn(mixedCase);

        assertNotNull(response.cookie(SESSION_COOKIE));
        assertAudited(token, "LOGIN_SUCCESS", "password proxy=Owner@Example.com");
        assertAudited(token, "LOGIN_FAILED", "password proxy=" + ProxyIssuerResource.OWNER_EMAIL);
    }

    @Test
    @Order(8)
    void anotherProxyIdentityCannotSignInWithTheRightPassword() {
        String intruder = "intruder-" + UUID.randomUUID() + "@example.com";

        Response response = signIn(ProxyTokens.signed(FIRST, "first", ProxyTokens.claims(intruder)));

        assertTrue(response.header("Location").endsWith("/ui/login?error=1"));
        assertNull(response.cookie(SESSION_COOKIE));
        assertAudited(owner(FIRST, "first"), "LOGIN_PROXY_MISMATCH", "password proxy=" + intruder);
    }

    @Test
    @Order(9)
    void aServiceTokenCannotSignInToTheWebUi() {
        Response response = signIn(ProxyTokens.signed(FIRST, "first", ProxyTokens.serviceTokenClaims()));

        assertTrue(response.header("Location").endsWith("/ui/login?error=1"));
        assertNull(response.cookie(SESSION_COOKIE));
    }

    @Test
    @Order(10)
    void anUnknownKeyIdThatNeverAppearsDoesNotCauseADownloadPerRequest() {
        pause(PAST_REFRESH_INTERVAL);
        int before = downloads();
        String token = owner(SECOND, "never-published");

        for (int i = 0; i < 10; i++) {
            apiWithKey(token).when().get("/api/v1/info")
                    .then()
                    .statusCode(403);
        }

        int during = downloads() - before;
        assertTrue(during >= 1 && during <= 2, "downloads for 10 requests: " + during);
    }

    @Test
    @Order(11)
    void anUnknownKeyIdThatAppearsAfterARefreshIsAccepted() {
        publish(ProxyTokens.jwk(FIRST, "first") + "," + ProxyTokens.jwk(SECOND, "second"));
        pause(PAST_REFRESH_INTERVAL);

        Response signedIn = signIn(owner(SECOND, "second"));

        assertNotNull(signedIn.cookie(SESSION_COOKIE));
        apiWithKey(owner(SECOND, "second")).when().get("/api/v1/info")
                .then()
                .statusCode(200);
    }

    @Test
    @Order(12)
    void anInvitedUserIsBoundToTheirOwnIdentityAndNobodyElseIsSignedInAsThem() {
        String ownerToken = owner(FIRST, "first");
        TestUser invited = invite(ownerToken);
        String theirs = ProxyTokens.signed(FIRST, "first", ProxyTokens.claims(invited.email()));

        assertEquals("/ui/login?error=1", destination(signIn(ownerToken, invited.username(), invited.password())));
        assertEquals("/ui/login?error=1", destination(signIn(theirs)));
        Response own = signIn(theirs, invited.username(), invited.password());
        assertEquals("/ui/login/totp", destination(own));

        Response secondFactorOfAnotherIdentity = withAssertion(ownerToken)
                .cookie("ahem-totp-challenge", own.cookie("ahem-totp-challenge"))
                .formParam("code", invited.recoveryCodes().peek())
                .when().post("/ui/login/totp");

        assertEquals("/ui/login/totp?error=1", destination(secondFactorOfAnotherIdentity));
        assertNull(secondFactorOfAnotherIdentity.cookie(SESSION_COOKIE));
        assertAudited(ownerToken, "LOGIN_PROXY_MISMATCH", "password proxy=" + invited.email());
    }

    private static TestUser invite(String ownerToken) {
        RestAssured.requestSpecification = new RequestSpecBuilder().addHeader(HEADER, ownerToken).build();
        try {
            return TestUsers.create("editor");
        } finally {
            RestAssured.requestSpecification = null;
        }
    }

    private static String destination(Response response) {
        URI location = URI.create(response.then().statusCode(302).extract().header("Location"));
        return location.getRawQuery() == null ? location.getPath() : location.getPath() + "?" + location.getRawQuery();
    }

    private static String owner(KeyPair keys, String keyId) {
        return ProxyTokens.signed(keys, keyId, ProxyTokens.claims(ProxyIssuerResource.OWNER_EMAIL));
    }

    private static RequestSpecification withAssertion(String token) {
        return given().redirects().follow(false).header(HEADER, token);
    }

    private static RequestSpecification apiWithKey(String token) {
        return withAssertion(token).header("Authorization", "Bearer " + SecurityTestResource.ADMIN_KEY);
    }

    private static Response signIn(String token) {
        return signIn(token, SecurityTestResource.ADMIN_USERNAME, SecurityTestResource.ADMIN_PASSWORD);
    }

    private static Response signIn(String token, String username, String password) {
        return withAssertion(token)
                .formParam("j_username", username)
                .formParam("j_password", password)
                .when().post("/ui/j_security_check");
    }

    private static void assertAudited(String token, String action, String target) {
        apiWithKey(token).queryParam("size", 100).when().get("/api/v1/admin/audit")
                .then()
                .statusCode(200)
                .body("findAll { it.action == '" + action + "' }.target", hasItem(target));
    }

    private void publish(String keys) {
        issuer.stubFor(get(urlPathEqualTo(ProxyIssuerResource.CERTS_PATH)).willReturn(aResponse()
                .withStatus(200)
                .withHeader("Content-Type", "application/json")
                .withBody("{\"keys\":[" + keys + "],\"public_certs\":[]}")));
    }

    private int downloads() {
        return issuer.findAll(getRequestedFor(urlPathEqualTo(ProxyIssuerResource.CERTS_PATH))).size();
    }

    private static void pause(Duration duration) {
        try {
            Thread.sleep(duration.toMillis());
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(interrupted);
        }
    }
}
