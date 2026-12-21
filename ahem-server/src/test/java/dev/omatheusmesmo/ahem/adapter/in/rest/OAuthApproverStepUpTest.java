package dev.omatheusmesmo.ahem.adapter.in.rest;

import static dev.omatheusmesmo.ahem.support.SecurityTestResource.ADMIN_PASSWORD;
import static dev.omatheusmesmo.ahem.support.SecurityTestResource.ADMIN_USERNAME;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.adapter.in.security.WebSessionCodec;
import dev.omatheusmesmo.ahem.adapter.in.security.WebSessionInfo;
import dev.omatheusmesmo.ahem.application.security.TotpCodec;
import dev.omatheusmesmo.ahem.application.security.oauth.PkceVerifier;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.restassured.http.ContentType;
import io.restassured.response.ExtractableResponse;
import io.restassured.response.Response;

@QuarkusTest
@TestProfile(OAuthApproverStepUpTestProfile.class)
class OAuthApproverStepUpTest {

    private static final String SESSION_COOKIE = "ahem-session";
    private static final String VERIFIER = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk";
    private static final String CHALLENGE = PkceVerifier.computeChallenge(VERIFIER);
    private static final String REDIRECT_URI = "http://127.0.0.1:8765/callback";
    private static final Pattern CSRF_PATTERN = Pattern.compile("name=\"csrf-token\" value=\"([^\"]+)\"");
    private static final Pattern SECRET_PATTERN = Pattern.compile("class=\"totp-secret\">([A-Z2-7]+)<");
    private static final Pattern STEP_UP_LINK_PATTERN = Pattern.compile("href=\"(/ui/security/step-up\\?[^\"]+)\"");

    @Inject
    WebSessionCodec codec;

    @Inject
    Clock clock;

    @Test
    void approverGrantRequiresFreshStepUpThenSucceedsOnTheSameRequest() {
        String clientId = given()
                .contentType(ContentType.JSON)
                .body("{\"client_name\":\"oauth-stepup-" + UUID.randomUUID() + "\",\"redirect_uris\":[\""
                        + REDIRECT_URI + "\"],\"token_endpoint_auth_method\":\"none\"}")
                .when().post("/oauth/register")
                .then()
                .statusCode(201)
                .extract().path("client_id");

        ExtractableResponse<Response> initialLogin = given().redirects().follow(false)
                .formParam("j_username", ADMIN_USERNAME)
                .formParam("j_password", ADMIN_PASSWORD)
                .when().post("/ui/j_security_check")
                .then()
                .statusCode(302)
                .extract();
        String enrolmentSession = initialLogin.cookie(SESSION_COOKIE);
        assertNotNull(enrolmentSession);

        String enrolmentHtml = given().cookie(SESSION_COOKIE, enrolmentSession)
                .when().get("/ui/security/totp")
                .then()
                .statusCode(200)
                .extract().asString();
        byte[] secret = TotpCodec.decodeBase32(extract(SECRET_PATTERN, enrolmentHtml));
        long baseStep = stableTotpStep();

        ExtractableResponse<Response> confirmed = given().redirects().follow(false)
                .cookie(SESSION_COOKIE, enrolmentSession)
                .formParam("csrf-token", extract(CSRF_PATTERN, enrolmentHtml))
                .formParam("code", TotpCodec.generateCodeForStep(secret, baseStep - 1, 6))
                .when().post("/ui/security/totp/confirm")
                .then()
                .statusCode(200)
                .extract();
        String enrolledSession = confirmed.cookie(SESSION_COOKIE);
        assertNotNull(enrolledSession);
        String staleSession = staleStepUpSession(enrolledSession);

        String consentHtml = authorizeGet(clientId, staleSession);
        assertTrue(consentHtml.contains("value=\"editor\" checked"));

        String csrf = extract(CSRF_PATTERN, consentHtml);
        String stepUpRequired = given().redirects().follow(false)
                .cookie(SESSION_COOKIE, staleSession)
                .formParam("csrf-token", csrf)
                .formParam("decision", "approve")
                .formParam("client_id", clientId)
                .formParam("redirect_uri", REDIRECT_URI)
                .formParam("state", "stepup-state")
                .formParam("code_challenge", CHALLENGE)
                .formParam("code_challenge_method", "S256")
                .formParam("role", "approver")
                .when().post("/oauth/authorize")
                .then()
                .statusCode(200)
                .header("Location", nullValue())
                .body(containsString("Granting approver access requires a fresh step-up verification"))
                .extract().asString();

        String stepUpUrl = extract(STEP_UP_LINK_PATTERN, stepUpRequired);
        String returnTo = URLDecoder.decode(
                URI.create(stepUpUrl).getRawQuery().substring("returnTo=".length()), StandardCharsets.UTF_8);
        assertTrue(returnTo.startsWith("/oauth/authorize?"));
        assertLocalReturnTo(returnTo);

        String stepUpHtml = given().cookie(SESSION_COOKIE, staleSession)
                .when().get(stepUpUrl)
                .then()
                .statusCode(200)
                .extract().asString();

        ExtractableResponse<Response> verified = given().redirects().follow(false)
                .cookie(SESSION_COOKIE, staleSession)
                .formParam("csrf-token", extract(CSRF_PATTERN, stepUpHtml))
                .formParam("returnTo", returnTo)
                .formParam("code", TotpCodec.generateCodeForStep(secret, baseStep + 1, 6))
                .when().post("/ui/security/step-up")
                .then()
                .statusCode(303)
                .header("Location", containsString("/oauth/authorize?"))
                .extract();
        String freshSession = verified.cookie(SESSION_COOKIE);
        assertNotNull(freshSession);

        String freshConsent = authorizeGet(clientId, freshSession);
        String redirectLocation = given().redirects().follow(false)
                .cookie(SESSION_COOKIE, freshSession)
                .formParam("csrf-token", extract(CSRF_PATTERN, freshConsent))
                .formParam("decision", "approve")
                .formParam("client_id", clientId)
                .formParam("redirect_uri", REDIRECT_URI)
                .formParam("state", "stepup-state")
                .formParam("code_challenge", CHALLENGE)
                .formParam("code_challenge_method", "S256")
                .formParam("role", "approver")
                .when().post("/oauth/authorize")
                .then()
                .statusCode(302)
                .extract().header("Location");
        Map<String, String> query = queryParams(redirectLocation);
        assertTrue(query.containsKey("code"));
        assertNotNull(query.get("code"));
        assertTrue(freshConsent.contains("value=\"editor\" checked"));

        given()
                .formParam("grant_type", "authorization_code")
                .formParam("code", query.get("code"))
                .formParam("redirect_uri", REDIRECT_URI)
                .formParam("client_id", clientId)
                .formParam("code_verifier", VERIFIER)
                .when().post("/oauth/token")
                .then()
                .statusCode(200)
                .body("token_type", equalTo("Bearer"))
                .body("scope", equalTo("approver"))
                .body("access_token", notNullValue());
    }

    private static void assertLocalReturnTo(String returnTo) {
        assertTrue(!returnTo.startsWith("http:") && !returnTo.startsWith("https:")
                && !returnTo.startsWith("//") && !returnTo.contains("\\"));
    }

    private String staleStepUpSession(String cookie) {
        WebSessionInfo info = codec.decodeSession(cookie).orElseThrow();
        WebSessionInfo stale = new WebSessionInfo(
                info.sessionId(),
                info.userId(),
                info.username(),
                info.sessionVersion(),
                info.createdAt(),
                info.lastActiveAt(),
                clock.instant().minus(Duration.ofHours(1)),
                info.totpEnrolled());
        return codec.encodeSession(stale);
    }

    private static String authorizeGet(String clientId, String session) {
        return given().cookie(SESSION_COOKIE, session)
                .queryParam("response_type", "code")
                .queryParam("client_id", clientId)
                .queryParam("redirect_uri", REDIRECT_URI)
                .queryParam("state", "stepup-state")
                .queryParam("code_challenge", CHALLENGE)
                .queryParam("code_challenge_method", "S256")
                .queryParam("scope", "approver")
                .when().get("/oauth/authorize")
                .then()
                .statusCode(200)
                .body(containsString("requests access to your Ahem server"))
                .extract().asString();
    }

    private static long stableTotpStep() {
        long epochSeconds = Instant.now().getEpochSecond();
        long remaining = 30L - (epochSeconds % 30L);
        if (remaining <= 4L) {
            try {
                Thread.sleep((remaining + 1L) * 1000L);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        }
        return TotpCodec.timeStep(Instant.now());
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
