package dev.omatheusmesmo.ahem.adapter.in.rest;

import static dev.omatheusmesmo.ahem.support.SecurityTestResource.ADMIN_PASSWORD;
import static dev.omatheusmesmo.ahem.support.SecurityTestResource.ADMIN_USERNAME;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.notNullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Arrays;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.application.security.TotpCodec;
import dev.omatheusmesmo.ahem.application.security.oauth.PkceVerifier;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.restassured.http.ContentType;
import io.restassured.response.ExtractableResponse;
import io.restassured.response.Response;
import io.restassured.response.ValidatableResponse;

@QuarkusTest
@TestProfile(OAuthApproverStepUpTestProfile.class)
class OAuthApproverStepUpTest {

    private static final String SESSION_COOKIE = "ahem-session";
    private static final String PENDING_ENROLMENT_COOKIE = "ahem-totp-enrolment";
    private static final String VERIFIER = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk";
    private static final String CHALLENGE = PkceVerifier.computeChallenge(VERIFIER);
    private static final String REDIRECT_URI = "http://127.0.0.1:8765/callback";
    private static final String STATE = "stepup-state";
    private static final long STEP_UP_WINDOW_MILLIS = 6_000L;
    private static final Pattern CSRF_PATTERN = Pattern.compile("name=\"csrf-token\" value=\"([^\"]+)\"");
    private static final Pattern SECRET_PATTERN = Pattern.compile("class=\"totp-secret\">([A-Z2-7]+)<");
    private static final Pattern STEP_UP_LINK_PATTERN = Pattern.compile("href=\"(/ui/security/step-up\\?[^\"]+)\"");

    @Test
    void approverGrantNeedsFreshStepUpWhileReaderAndEditorGrantsStayUnchanged() {
        String clientId = registerClient();

        ExtractableResponse<Response> initialLogin = postPassword();
        assertEquals(302, initialLogin.statusCode());
        String enrolmentSession = initialLogin.cookie(SESSION_COOKIE);
        assertNotNull(enrolmentSession);

        ExtractableResponse<Response> enrolmentPage = given().cookie(SESSION_COOKIE, enrolmentSession)
                .when().get("/ui/security/totp")
                .then()
                .statusCode(200)
                .extract();
        String enrolmentHtml = enrolmentPage.asString();
        String pendingEnrolment = enrolmentPage.cookie(PENDING_ENROLMENT_COOKIE);
        assertNotNull(pendingEnrolment, "the enrolment page issues the pending secret cookie");
        byte[] secret = TotpCodec.decodeBase32(extract(SECRET_PATTERN, enrolmentHtml));
        long enrolmentStep = stableTotpStep();

        ExtractableResponse<Response> confirmed = given().redirects().follow(false)
                .cookie(SESSION_COOKIE, enrolmentSession)
                .cookie(PENDING_ENROLMENT_COOKIE, pendingEnrolment)
                .formParam("csrf-token", extract(CSRF_PATTERN, enrolmentHtml))
                .formParam("code", TotpCodec.generateCodeForStep(secret, enrolmentStep - 1, 6))
                .when().post("/ui/security/totp/confirm")
                .then()
                .statusCode(200)
                .extract();
        String enrolledSession = confirmed.cookie(SESSION_COOKIE);
        assertNotNull(enrolledSession);
        waitPastStepUpWindow();

        assertReaderAndEditorGrantsAreUnchanged(clientId, enrolledSession);
        assertApproverGrantStopsAtStepUp(clientId, enrolledSession, secret, enrolmentStep);
    }

    private void assertReaderAndEditorGrantsAreUnchanged(String clientId, String session) {
        for (String role : new String[] { "reader", "editor" }) {
            ExtractableResponse<Response> granted = submitDecision(clientId, session,
                    consentCsrf(clientId, session), role);
            assertEquals(302, granted.statusCode(), "a " + role + " grant needs no step-up");
            String code = queryParams(granted.header("Location")).get("code");
            assertNotNull(code);
            exchangeCode(clientId, code)
                    .body("scope", equalTo(role));
        }
    }

    private void assertApproverGrantStopsAtStepUp(String clientId, String staleSession, byte[] secret,
            long enrolmentStep) {
        String consentHtml = authorizeGet(clientId, staleSession);
        assertTrue(consentHtml.contains("value=\"editor\" checked"));
        assertTrue(consentHtml.contains("Approver is never preselected"));

        ExtractableResponse<Response> stepUpRequired = submitDecision(clientId, staleSession,
                extract(CSRF_PATTERN, consentHtml), "approver");
        assertEquals(200, stepUpRequired.statusCode());
        assertNull(stepUpRequired.header("Location"));
        String stepUpRequiredHtml = stepUpRequired.asString();
        assertTrue(stepUpRequiredHtml.contains("needs a fresh authenticator check"));
        String stepUpUrl = extract(STEP_UP_LINK_PATTERN, stepUpRequiredHtml);
        String returnTo = URLDecoder.decode(
                URI.create(stepUpUrl).getRawQuery().substring("returnTo=".length()), StandardCharsets.UTF_8);
        assertLocalAuthorizeTarget(returnTo);

        ExtractableResponse<Response> rejectedTarget = given().redirects().follow(false)
                .cookie(SESSION_COOKIE, staleSession)
                .formParam("csrf-token", pageCsrf(stepUpUrl, staleSession))
                .formParam("returnTo", "https://evil.example/oauth/authorize?client_id=x")
                .formParam("code", TotpCodec.generateCodeForStep(secret, enrolmentStep + 100, 6))
                .when().post("/ui/security/step-up")
                .then()
                .statusCode(303)
                .extract();
        assertEquals("/ui/security/step-up?error=1&returnTo=%2Fui%2Fdashboard",
                pathAndQuery(rejectedTarget.header("Location")));

        ExtractableResponse<Response> verified = given().redirects().follow(false)
                .cookie(SESSION_COOKIE, staleSession)
                .formParam("csrf-token", pageCsrf(stepUpUrl, staleSession))
                .formParam("returnTo", returnTo)
                .formParam("code", TotpCodec.generateCodeForStep(secret,
                        Math.max(TotpCodec.timeStep(Instant.now()), enrolmentStep + 1), 6))
                .when().post("/ui/security/step-up")
                .then()
                .statusCode(303)
                .header("Location", containsString("/oauth/authorize?"))
                .extract();
        String freshSession = verified.cookie(SESSION_COOKIE);
        assertNotNull(freshSession);
        assertLocalAuthorizeTarget(pathAndQuery(verified.header("Location")));

        String freshConsent = authorizeGet(clientId, freshSession);
        ExtractableResponse<Response> approved = submitDecision(clientId, freshSession,
                extract(CSRF_PATTERN, freshConsent), "approver");
        assertEquals(302, approved.statusCode());
        Map<String, String> query = queryParams(approved.header("Location"));
        assertNotNull(query.get("code"));
        assertEquals(STATE, query.get("state"));

        exchangeCode(clientId, query.get("code"))
                .body("token_type", equalTo("Bearer"))
                .body("scope", equalTo("approver"))
                .body("access_token", notNullValue());
    }

    private static String registerClient() {
        return given()
                .contentType(ContentType.JSON)
                .body("{\"client_name\":\"oauth-stepup-" + UUID.randomUUID() + "\",\"redirect_uris\":[\""
                        + REDIRECT_URI + "\"],\"token_endpoint_auth_method\":\"none\"}")
                .when().post("/oauth/register")
                .then()
                .statusCode(201)
                .extract().path("client_id");
    }

    private static ExtractableResponse<Response> postPassword() {
        return given().redirects().follow(false)
                .formParam("j_username", ADMIN_USERNAME)
                .formParam("j_password", ADMIN_PASSWORD)
                .when().post("/ui/j_security_check")
                .then()
                .extract();
    }

    private static String authorizeGet(String clientId, String session) {
        return given().cookie(SESSION_COOKIE, session)
                .queryParam("response_type", "code")
                .queryParam("client_id", clientId)
                .queryParam("redirect_uri", REDIRECT_URI)
                .queryParam("state", STATE)
                .queryParam("code_challenge", CHALLENGE)
                .queryParam("code_challenge_method", "S256")
                .queryParam("scope", "approver")
                .when().get("/oauth/authorize")
                .then()
                .statusCode(200)
                .body(containsString("requests access to your Ahem server"))
                .extract().asString();
    }

    private static String consentCsrf(String clientId, String session) {
        return extract(CSRF_PATTERN, authorizeGet(clientId, session));
    }

    private static String pageCsrf(String path, String session) {
        String html = given().cookie(SESSION_COOKIE, session)
                .when().get(path)
                .then()
                .statusCode(200)
                .extract().asString();
        return extract(CSRF_PATTERN, html);
    }

    private static ExtractableResponse<Response> submitDecision(String clientId, String session, String csrf,
            String role) {
        return given().redirects().follow(false)
                .cookie(SESSION_COOKIE, session)
                .formParam("csrf-token", csrf)
                .formParam("decision", "approve")
                .formParam("client_id", clientId)
                .formParam("redirect_uri", REDIRECT_URI)
                .formParam("state", STATE)
                .formParam("code_challenge", CHALLENGE)
                .formParam("code_challenge_method", "S256")
                .formParam("role", role)
                .when().post("/oauth/authorize")
                .then()
                .extract();
    }

    private static ValidatableResponse exchangeCode(String clientId, String code) {
        return given()
                .formParam("grant_type", "authorization_code")
                .formParam("code", code)
                .formParam("redirect_uri", REDIRECT_URI)
                .formParam("client_id", clientId)
                .formParam("code_verifier", VERIFIER)
                .when().post("/oauth/token")
                .then()
                .statusCode(200);
    }

    private static void assertLocalAuthorizeTarget(String target) {
        assertTrue(target.startsWith("/oauth/authorize?"), "the step-up target must be a local authorization path");
        assertFalse(target.startsWith("//"));
        assertFalse(target.contains("://"));
        assertFalse(target.contains("\\"));
        assertTrue(target.chars().noneMatch(character -> character < 0x20 || character == 0x7F));
    }

    private static void waitPastStepUpWindow() {
        try {
            Thread.sleep(STEP_UP_WINDOW_MILLIS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for the step-up window", interrupted);
        }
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

    private static String pathAndQuery(String location) {
        URI uri = URI.create(location);
        return uri.getRawQuery() == null ? uri.getRawPath() : uri.getRawPath() + "?" + uri.getRawQuery();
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
