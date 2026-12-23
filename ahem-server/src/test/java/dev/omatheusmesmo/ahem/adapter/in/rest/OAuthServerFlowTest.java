package dev.omatheusmesmo.ahem.adapter.in.rest;

import static dev.omatheusmesmo.ahem.support.SecurityTestResource.ADMIN_PASSWORD;
import static dev.omatheusmesmo.ahem.support.SecurityTestResource.ADMIN_USERNAME;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.startsWith;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.application.security.oauth.PkceVerifier;
import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.SecurityTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import io.restassured.response.ExtractableResponse;
import io.restassured.response.Response;

@QuarkusTest
class OAuthServerFlowTest {

    private static final String SESSION_COOKIE = "ahem-session";
    private static final String VERIFIER = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk";
    private static final String CHALLENGE = PkceVerifier.computeChallenge(VERIFIER);
    private static final Pattern CSRF_PATTERN = Pattern.compile("name=\"csrf-token\" value=\"([^\"]+)\"");
    private static final Pattern GRANT_ID_PATTERN = Pattern.compile(
            "action=\"/ui/access/grants/revoke\"[^>]*>\\s*<input[^>]*>\\s*<input type=\"hidden\" name=\"id\" value=\"([^\"]+)\"");

    @Test
    void metadataIsPublicAndAdvertisesS256PkceEndpoints() {
        given()
                .when().get("/.well-known/oauth-authorization-server")
                .then()
                .statusCode(200)
                .body("authorization_endpoint", containsString("/oauth/authorize"))
                .body("token_endpoint", containsString("/oauth/token"))
                .body("registration_endpoint", containsString("/oauth/register"))
                .body("revocation_endpoint", containsString("/oauth/revoke"))
                .body("code_challenge_methods_supported", hasItem("S256"))
                .body("token_endpoint_auth_methods_supported", hasItem("none"));
    }

    @Test
    void fullBrowserPkceFlowRotationReuseDetectionAndWebUiRevocation() {
        String clientName = "oauth-test-cli";
        String registeredRedirect = "http://127.0.0.1:8765/callback";
        String dynamicRedirect = "http://127.0.0.1:43210/callback";

        String clientId = given()
                .contentType(ContentType.JSON)
                .body("{\"client_name\":\"" + clientName + "\",\"redirect_uris\":[\"" + registeredRedirect
                        + "\"],\"token_endpoint_auth_method\":\"none\"}")
                .when().post("/oauth/register")
                .then()
                .statusCode(201)
                .body("client_id", notNullValue())
                .extract().path("client_id");

        given().redirects().follow(false)
                .queryParam("response_type", "code")
                .queryParam("client_id", clientId)
                .queryParam("redirect_uri", dynamicRedirect)
                .queryParam("state", "xyz-state")
                .queryParam("code_challenge", CHALLENGE)
                .queryParam("code_challenge_method", "S256")
                .queryParam("scope", "approver reader")
                .when().get("/oauth/authorize")
                .then()
                .statusCode(302)
                .header("Location", containsString("/ui/login"));

        String session = login(SecurityTestResource.ADMIN_USERNAME, SecurityTestResource.ADMIN_PASSWORD)
                .cookie(SESSION_COOKIE);

        String consentHtml = given().cookie(SESSION_COOKIE, session)
                .queryParam("response_type", "code")
                .queryParam("client_id", clientId)
                .queryParam("redirect_uri", dynamicRedirect)
                .queryParam("state", "xyz-state")
                .queryParam("code_challenge", CHALLENGE)
                .queryParam("code_challenge_method", "S256")
                .queryParam("scope", "approver reader")
                .when().get("/oauth/authorize")
                .then()
                .statusCode(200)
                .body(containsString(clientName))
                .body(containsString(dynamicRedirect))
                .body(containsString("value=\"reader\" checked"))
                .extract().asString();

        String csrf = extract(CSRF_PATTERN, consentHtml);

        String redirectLocation = given().redirects().follow(false)
                .cookie(SESSION_COOKIE, session)
                .formParam("csrf-token", csrf)
                .formParam("decision", "approve")
                .formParam("client_id", clientId)
                .formParam("redirect_uri", dynamicRedirect)
                .formParam("state", "xyz-state")
                .formParam("code_challenge", CHALLENGE)
                .formParam("code_challenge_method", "S256")
                .formParam("role", "reader")
                .when().post("/oauth/authorize")
                .then()
                .statusCode(302)
                .extract().header("Location");

        Map<String, String> query = queryParams(redirectLocation);
        assertEquals("xyz-state", query.get("state"));
        String code = query.get("code");
        assertNotNull(code);

        given()
                .formParam("grant_type", "authorization_code")
                .formParam("code", code)
                .formParam("redirect_uri", dynamicRedirect)
                .formParam("client_id", clientId)
                .formParam("code_verifier", VERIFIER + "bad")
                .when().post("/oauth/token")
                .then()
                .statusCode(400)
                .body("error", equalTo("invalid_grant"));

        ExtractableResponse<Response> tokenResponse = given()
                .formParam("grant_type", "authorization_code")
                .formParam("code", code)
                .formParam("redirect_uri", dynamicRedirect)
                .formParam("client_id", clientId)
                .formParam("code_verifier", VERIFIER)
                .when().post("/oauth/token")
                .then()
                .statusCode(200)
                .body("token_type", equalTo("Bearer"))
                .body("scope", equalTo("reader"))
                .extract();

        String accessToken = tokenResponse.path("access_token");
        String refreshToken = tokenResponse.path("refresh_token");
        assertTrue(accessToken.startsWith("aht_"));
        assertTrue(refreshToken.startsWith("ahr_"));

        given().header("Authorization", "Bearer " + accessToken)
                .when().get("/api/v1/info")
                .then()
                .statusCode(200);

        given().header("Authorization", "Bearer " + accessToken)
                .when().get("/api/v1/api-keys")
                .then()
                .statusCode(403);

        ApiKeys.asAdmin()
                .when().get("/api/v1/info")
                .then()
                .statusCode(200);

        ExtractableResponse<Response> rotated = given()
                .formParam("grant_type", "refresh_token")
                .formParam("refresh_token", refreshToken)
                .formParam("client_id", clientId)
                .when().post("/oauth/token")
                .then()
                .statusCode(200)
                .extract();

        String rotatedAccess = rotated.path("access_token");
        String rotatedRefresh = rotated.path("refresh_token");

        given().header("Authorization", "Bearer " + rotatedAccess)
                .when().get("/api/v1/info")
                .then()
                .statusCode(200);

        String accessPageHtml = given().cookie(SESSION_COOKIE, session)
                .when().get("/ui/access")
                .then()
                .statusCode(200)
                .body(containsString(clientName))
                .extract().asString();

        String accessCsrf = extract(CSRF_PATTERN, accessPageHtml);
        String grantId = extract(GRANT_ID_PATTERN, accessPageHtml);

        given()
                .formParam("grant_type", "refresh_token")
                .formParam("refresh_token", refreshToken)
                .formParam("client_id", clientId)
                .when().post("/oauth/token")
                .then()
                .statusCode(400)
                .body("error", equalTo("invalid_grant"));

        given().header("Authorization", "Bearer " + rotatedAccess)
                .when().get("/api/v1/info")
                .then()
                .statusCode(401);

        given().redirects().follow(false)
                .cookie(SESSION_COOKIE, session)
                .formParam("csrf-token", accessCsrf)
                .formParam("id", grantId)
                .when().post("/ui/access/grants/revoke")
                .then()
                .statusCode(303)
                .header("Location", containsString("/ui/access"));

        given()
                .formParam("token", rotatedRefresh)
                .formParam("client_id", clientId)
                .when().post("/oauth/revoke")
                .then()
                .statusCode(200);
    }

    @Test
    void approverScopeIsNeverPreselectedOnTheConsentPage() {
        String clientId = registerClient("oauth-scope-test-" + UUID.randomUUID(),
                "http://127.0.0.1:8765/callback");

        given().cookie(SESSION_COOKIE, adminSession())
                .queryParam("response_type", "code")
                .queryParam("client_id", clientId)
                .queryParam("redirect_uri", "http://127.0.0.1:8765/callback")
                .queryParam("code_challenge", CHALLENGE)
                .queryParam("code_challenge_method", "S256")
                .queryParam("scope", "approver")
                .when().get("/oauth/authorize")
                .then()
                .statusCode(200)
                .body(containsString("value=\"editor\" checked"))
                .body(not(containsString("value=\"approver\" checked")));
    }

    @Test
    void consentPageNamesNonLoopbackRedirectHostAndStaysQuietForLoopback() {
        String loopbackClient = registerClient("oauth-loopback-test-" + UUID.randomUUID(),
                "http://127.0.0.1:8765/callback");
        String externalClient = registerClient("oauth-external-test-" + UUID.randomUUID(),
                "https://client.example.com/callback");
        String session = adminSession();

        given().cookie(SESSION_COOKIE, session)
                .queryParam("response_type", "code")
                .queryParam("client_id", loopbackClient)
                .queryParam("redirect_uri", "http://127.0.0.1:8765/callback")
                .queryParam("code_challenge", CHALLENGE)
                .queryParam("code_challenge_method", "S256")
                .when().get("/oauth/authorize")
                .then()
                .statusCode(200)
                .body(not(containsString("will receive the authorization code")));

        given().cookie(SESSION_COOKIE, session)
                .queryParam("response_type", "code")
                .queryParam("client_id", externalClient)
                .queryParam("redirect_uri", "https://client.example.com/callback")
                .queryParam("code_challenge", CHALLENGE)
                .queryParam("code_challenge_method", "S256")
                .when().get("/oauth/authorize")
                .then()
                .statusCode(200)
                .body(containsString("will receive the authorization code"))
                .body(containsString("<strong>client.example.com</strong>"));
    }

    @Test
    void localhostClientSignsInOnAnotherPort() {
        String clientId = registerClient("oauth-localhost-test-" + UUID.randomUUID(),
                "http://localhost:8765/callback");
        String dynamicRedirect = "http://localhost:43210/callback";
        String session = adminSession();

        String consentHtml = given().cookie(SESSION_COOKIE, session)
                .queryParam("response_type", "code")
                .queryParam("client_id", clientId)
                .queryParam("redirect_uri", dynamicRedirect)
                .queryParam("code_challenge", CHALLENGE)
                .queryParam("code_challenge_method", "S256")
                .when().get("/oauth/authorize")
                .then()
                .statusCode(200)
                .body(not(containsString("will receive the authorization code")))
                .extract().asString();

        String location = given().redirects().follow(false)
                .cookie(SESSION_COOKIE, session)
                .formParam("csrf-token", extract(CSRF_PATTERN, consentHtml))
                .formParam("decision", "approve")
                .formParam("client_id", clientId)
                .formParam("redirect_uri", dynamicRedirect)
                .formParam("code_challenge", CHALLENGE)
                .formParam("code_challenge_method", "S256")
                .formParam("role", "reader")
                .when().post("/oauth/authorize")
                .then()
                .statusCode(302)
                .header("Location", startsWith(dynamicRedirect + "?code="))
                .extract().header("Location");

        given()
                .formParam("grant_type", "authorization_code")
                .formParam("code", queryParams(location).get("code"))
                .formParam("redirect_uri", dynamicRedirect)
                .formParam("client_id", clientId)
                .formParam("code_verifier", VERIFIER)
                .when().post("/oauth/token")
                .then()
                .statusCode(200)
                .body("access_token", notNullValue());

        given().cookie(SESSION_COOKIE, session)
                .queryParam("response_type", "code")
                .queryParam("client_id", clientId)
                .queryParam("redirect_uri", "http://127.0.0.1:43210/callback")
                .queryParam("code_challenge", CHALLENGE)
                .queryParam("code_challenge_method", "S256")
                .when().get("/oauth/authorize")
                .then()
                .statusCode(400)
                .body(containsString("redirect_uri does not match"))
                .body(not(containsString("value=\"approve\"")));
    }

    @Test
    void registrationRefusesALocalhostLookAlikeAndNamesTheAcceptedForms() {
        given()
                .contentType(ContentType.JSON)
                .body("{\"client_name\":\"look-alike\",\"redirect_uris\":[\"http://localhost.example.com:8765/callback\"],"
                        + "\"token_endpoint_auth_method\":\"none\"}")
                .when().post("/oauth/register")
                .then()
                .statusCode(400)
                .body("error", equalTo("invalid_redirect_uri"))
                .body("error_description", containsString("localhost, 127.0.0.1 or [::1]"));
    }

    @Test
    void stepUpReturnTargetRejectsAbsoluteUrlsAndProtocolRelativePaths() {
        String session = adminSession();

        for (String candidate : new String[] {
                "https://evil.example/oauth/authorize?client_id=x",
                "//evil.example/oauth/authorize?client_id=x",
                "/\\evil.example/oauth/authorize?client_id=x",
                "/ui/accounts\tx",
                "/ui/accounts\u007Fx",
                "/oauth/authorize?client_id=x\u0007" }) {
            String html = given().cookie(SESSION_COOKIE, session)
                    .queryParam("returnTo", candidate)
                    .when().get("/ui/security/step-up")
                    .then()
                    .statusCode(200)
                    .body(not(containsString("evil.example")))
                    .body(containsString("value=\"/ui/dashboard\""))
                    .extract().asString();
            assertTrue(html.contains("value=\"/ui/dashboard\""));
        }
    }

    private static String cachedAdminSession;

    private static String adminSession() {
        if (cachedAdminSession == null) {
            cachedAdminSession = login(ADMIN_USERNAME, ADMIN_PASSWORD).cookie(SESSION_COOKIE);
        }
        return cachedAdminSession;
    }

    private static String registerClient(String name, String redirectUri) {
        return given()
                .contentType(ContentType.JSON)
                .body("{\"client_name\":\"" + name + "\",\"redirect_uris\":[\"" + redirectUri
                        + "\"],\"token_endpoint_auth_method\":\"none\"}")
                .when().post("/oauth/register")
                .then()
                .statusCode(201)
                .extract().path("client_id");
    }

    private static ExtractableResponse<Response> login(String username, String password) {
        return given().redirects().follow(false)
                .formParam("j_username", username)
                .formParam("j_password", password)
                .when().post("/ui/j_security_check")
                .then()
                .statusCode(302)
                .extract();
    }

    private static String extract(Pattern pattern, String text) {
        Matcher matcher = pattern.matcher(text);
        assertTrue(matcher.find(), "Expected pattern " + pattern + " in HTML");
        return matcher.group(1);
    }

    private static Map<String, String> queryParams(String location) {
        String query = URI.create(location).getRawQuery();
        return Arrays.stream(query.split("&"))
                .map(pair -> pair.split("=", 2))
                .collect(Collectors.toMap(
                        parts -> URLDecoder.decode(parts[0], StandardCharsets.UTF_8),
                        parts -> parts.length > 1 ? URLDecoder.decode(parts[1], StandardCharsets.UTF_8) : ""));
    }
}
