package dev.omatheusmesmo.ahem.adapter.in.security;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.application.security.TotpCodec;
import dev.omatheusmesmo.ahem.support.SecurityTestResource;
import dev.omatheusmesmo.ahem.support.TotpSteps;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.restassured.response.ExtractableResponse;
import io.restassured.response.Response;

/**
 * Without proxy forwarding the client address is the connection peer, so a client-supplied X-Forwarded-For value must not
 * give a password guesser a fresh throttle key. The admin enrols TOTP first, so the failures take the per-address throttle
 * and not the account lock.
 */
@QuarkusTest
@TestProfile(LockoutWithoutProxyTestProfile.class)
class ClientSuppliedAddressLockoutTest {

    private static final String SESSION_COOKIE = "ahem-session";
    private static final String CHALLENGE_COOKIE = "ahem-totp-challenge";
    private static final String FORWARDED_FOR = "X-Forwarded-For";
    private static final String ADMIN = SecurityTestResource.ADMIN_USERNAME;
    private static final String PASSWORD = SecurityTestResource.ADMIN_PASSWORD;
    private static final int MAX_ATTEMPTS = 5;
    private static final String PASSWORD_REFUSED = "/ui/login?error=1";
    private static final Pattern CSRF_PATTERN = Pattern.compile("name=\"csrf-token\" value=\"([^\"]+)\"");
    private static final Pattern SECRET_PATTERN = Pattern.compile("class=\"totp-secret\">([A-Z2-7]+)<");

    @Test
    void aDifferentForwardedForValueEachTimeDoesNotSplitTheThrottleOfAUserWithTotp() {
        enrolAdminTotp();

        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            ExtractableResponse<Response> wrong = postPassword("198.51.100." + attempt, "not-the-password");
            assertEquals(302, wrong.statusCode());
            assertTrue(wrong.header("Location").endsWith(PASSWORD_REFUSED));
        }

        ExtractableResponse<Response> correctFromNewValue = postPassword("203.0.113.250", PASSWORD);
        assertEquals(302, correctFromNewValue.statusCode());
        assertTrue(correctFromNewValue.header("Location").endsWith(PASSWORD_REFUSED));
        assertChallengeCleared(correctFromNewValue);
        assertNull(correctFromNewValue.cookie(SESSION_COOKIE));
    }

    private static void enrolAdminTotp() {
        ExtractableResponse<Response> login = given().redirects().follow(false)
                .formParam("j_username", ADMIN)
                .formParam("j_password", PASSWORD)
                .when().post("/ui/j_security_check")
                .then().extract();
        assertTrue(login.header("Location").endsWith("/ui/security/totp"));
        String enrolmentSession = login.cookie(SESSION_COOKIE);
        assertNotNull(enrolmentSession);

        ExtractableResponse<Response> enrolment = given().cookie(SESSION_COOKIE, enrolmentSession)
                .when().get("/ui/security/totp")
                .then().statusCode(200)
                .extract();
        String enrolPage = enrolment.asString();
        byte[] secret = TotpCodec.decodeBase32(extractSingle(SECRET_PATTERN, enrolPage));
        String pendingEnrolment = enrolment.cookie(WebSessionCodec.PENDING_ENROLMENT_COOKIE);
        assertNotNull(pendingEnrolment);
        given().redirects().follow(false)
                .cookie(SESSION_COOKIE, enrolmentSession)
                .cookie(WebSessionCodec.PENDING_ENROLMENT_COOKIE, pendingEnrolment)
                .formParam("csrf-token", extractSingle(CSRF_PATTERN, enrolPage))
                .formParam("code", TotpCodec.generateCodeForStep(secret, TotpSteps.previousStep(), 6))
                .when().post("/ui/security/totp/confirm")
                .then().statusCode(200);
    }

    private static ExtractableResponse<Response> postPassword(String forwardedFor, String password) {
        return given().redirects().follow(false)
                .header(FORWARDED_FOR, forwardedFor)
                .formParam("j_username", ADMIN)
                .formParam("j_password", password)
                .when().post("/ui/j_security_check")
                .then().extract();
    }

    private static void assertChallengeCleared(ExtractableResponse<Response> response) {
        String challenge = response.cookie(CHALLENGE_COOKIE);
        assertTrue(challenge == null || challenge.isEmpty(), "A refused sign-in must not issue a challenge: " + challenge);
        String clearing = response.headers().getValues("Set-Cookie").stream()
                .filter(value -> value.startsWith(CHALLENGE_COOKIE + "="))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Expected the challenge cookie to be cleared"));
        assertTrue(clearing.toLowerCase(Locale.ROOT).contains("max-age=0"), "Expected Max-Age=0 in " + clearing);
    }

    private static String extractSingle(Pattern pattern, String html) {
        Matcher matcher = pattern.matcher(html);
        assertTrue(matcher.find(), "Expected pattern " + pattern + " in HTML");
        return matcher.group(1);
    }
}
