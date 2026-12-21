package dev.omatheusmesmo.ahem.adapter.in.web;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.endsWith;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;

import dev.omatheusmesmo.ahem.application.security.TotpCodec;
import dev.omatheusmesmo.ahem.support.SecurityTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.restassured.response.ExtractableResponse;
import io.restassured.response.Response;

@QuarkusTest
@TestProfile(CsrfTestProfile.class)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class CsrfSessionBindingTest {

    private static final String SESSION_COOKIE = "ahem-session";
    private static final Pattern CSRF_PATTERN = Pattern.compile("name=\"csrf-token\" value=\"([^\"]+)\"");
    private static final Pattern SECRET_PATTERN = Pattern.compile("class=\"totp-secret\">([A-Z2-7]+)<");

    @Test
    @Order(1)
    void tokenIssuedForOneSessionIsRejectedForAnotherSession() {
        String firstSession = login();
        String secondSession = login();

        String firstToken = extractCsrf(tokenPage(firstSession));
        String secondToken = extractCsrf(tokenPage(secondSession));
        assertNotEquals(firstToken, secondToken);

        given().redirects().follow(false)
                .cookie(SESSION_COOKIE, secondSession)
                .formParam(UiCsrf.FORM_FIELD, firstToken)
                .when().post("/ui/logout")
                .then()
                .statusCode(302)
                .header("Location", endsWith("/ui/error?message=Invalid%20request"));
    }

    @Test
    @Order(2)
    void formRenderedBeforeAStepUpIsAcceptedAfterTheCookieIsReissued() {
        String session = login();

        String enrollHtml = given().cookie(SESSION_COOKIE, session)
                .when().get("/ui/security/totp")
                .then().statusCode(200)
                .extract().asString();
        String tokenBeforeStepUp = extractCsrf(enrollHtml);
        byte[] secret = TotpCodec.decodeBase32(extractSingle(SECRET_PATTERN, enrollHtml));
        long currentStep = TotpCodec.timeStep(Instant.now());

        ExtractableResponse<Response> confirmation = given().redirects().follow(false)
                .cookie(SESSION_COOKIE, session)
                .formParam(UiCsrf.FORM_FIELD, tokenBeforeStepUp)
                .formParam("code", TotpCodec.generateCodeForStep(secret, currentStep, 6))
                .when().post("/ui/security/totp/confirm")
                .then().statusCode(200)
                .extract();
        String enrolledSession = confirmation.cookie(SESSION_COOKIE);
        assertNotNull(enrolledSession);
        assertNotEquals(session, enrolledSession);

        ExtractableResponse<Response> stepUp = given().redirects().follow(false)
                .cookie(SESSION_COOKIE, enrolledSession)
                .formParam(UiCsrf.FORM_FIELD, tokenBeforeStepUp)
                .formParam("code", TotpCodec.generateCodeForStep(secret, currentStep + 1, 6))
                .formParam("returnTo", "/ui/dashboard")
                .when().post("/ui/security/step-up")
                .then().statusCode(303)
                .extract();
        String steppedUpSession = stepUp.cookie(SESSION_COOKIE);
        assertNotNull(steppedUpSession);

        given().redirects().follow(false)
                .cookie(SESSION_COOKIE, steppedUpSession)
                .formParam(UiCsrf.FORM_FIELD, tokenBeforeStepUp)
                .when().post("/ui/logout")
                .then()
                .statusCode(302)
                .header("Location", endsWith("/ui/login"));
    }

    private static String tokenPage(String session) {
        return given().cookie(SESSION_COOKIE, session)
                .when().get("/ui/dashboard")
                .then().statusCode(200)
                .extract().asString();
    }

    private static String login() {
        return given().redirects().follow(false)
                .formParam("j_username", CsrfTestProfile.USERNAME)
                .formParam("j_password", SecurityTestResource.ADMIN_PASSWORD)
                .when().post("/ui/j_security_check")
                .then().statusCode(302)
                .extract().cookie(SESSION_COOKIE);
    }

    private static String extractCsrf(String html) {
        Matcher matcher = CSRF_PATTERN.matcher(html);
        assertTrue(matcher.find(), "Expected csrf-token input in rendered HTML");
        return matcher.group(1);
    }

    private static String extractSingle(Pattern pattern, String html) {
        Matcher matcher = pattern.matcher(html);
        assertTrue(matcher.find(), "Expected pattern " + pattern + " in HTML");
        return matcher.group(1);
    }
}
