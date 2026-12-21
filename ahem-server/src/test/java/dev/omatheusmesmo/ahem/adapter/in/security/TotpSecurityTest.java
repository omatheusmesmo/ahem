package dev.omatheusmesmo.ahem.adapter.in.security;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.notNullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.application.security.TotpCodec;
import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.SecurityTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.restassured.http.ContentType;
import io.restassured.response.ExtractableResponse;
import io.restassured.response.Response;

@QuarkusTest
@TestProfile(TotpRequiredTestProfile.class)
class TotpSecurityTest {

    private static final String SESSION_COOKIE = "ahem-session";
    private static final String CHALLENGE_COOKIE = "ahem-totp-challenge";
    private static final Pattern CSRF_PATTERN = Pattern.compile("name=\"csrf-token\" value=\"([^\"]+)\"");
    private static final Pattern SECRET_PATTERN = Pattern.compile("class=\"totp-secret\">([A-Z2-7]+)<");
    private static final Pattern RECOVERY_PATTERN = Pattern
            .compile("<li><code>([A-Z2-9]{4}-[A-Z2-9]{4}-[A-Z2-9]{4})</code></li>");

    @Test
    void fullTotpEnrolmentTwoStepLoginReplayRecoverySignOutStepUpApiKeyLifecycleLockoutAndAudit() {
        ExtractableResponse<Response> initialLogin = postPassword(
                SecurityTestResource.ADMIN_USERNAME, SecurityTestResource.ADMIN_PASSWORD);
        assertEquals(302, initialLogin.statusCode());
        assertTrue(initialLogin.header("Location").endsWith("/ui/security/totp"));
        String enrolmentSession = initialLogin.cookie(SESSION_COOKIE);
        assertNotNull(enrolmentSession);

        given().redirects().follow(false).cookie(SESSION_COOKIE, enrolmentSession)
                .when().get("/ui/dashboard")
                .then()
                .statusCode(302)
                .header("Location", containsString("/ui/security/totp"));

        String enrollHtml = given().cookie(SESSION_COOKIE, enrolmentSession)
                .when().get("/ui/security/totp")
                .then()
                .statusCode(200)
                .body(containsString("<svg "))
                .body(containsString("totp-secret"))
                .extract().asString();

        String base32Secret = extractSingle(SECRET_PATTERN, enrollHtml);
        String enrollCsrf = extractSingle(CSRF_PATTERN, enrollHtml);
        byte[] secretBytes = TotpCodec.decodeBase32(base32Secret);

        long baseStep = stableTotpStep();
        String enrollCode = TotpCodec.generateCodeForStep(secretBytes, baseStep - 1, 6);

        ExtractableResponse<Response> confirmed = given().redirects().follow(false)
                .cookie(SESSION_COOKIE, enrolmentSession)
                .formParam("csrf-token", enrollCsrf)
                .formParam("code", enrollCode)
                .when().post("/ui/security/totp/confirm")
                .then()
                .statusCode(200)
                .extract();

        List<String> recoveryCodes = extractAll(RECOVERY_PATTERN, confirmed.asString());
        assertEquals(10, recoveryCodes.size());
        String enrolledSession = confirmed.cookie(SESSION_COOKIE);
        assertNotNull(enrolledSession);

        given().cookie(SESSION_COOKIE, enrolledSession)
                .when().get("/ui/dashboard")
                .then()
                .statusCode(200);

        ExtractableResponse<Response> step1 = postPassword(
                SecurityTestResource.ADMIN_USERNAME, SecurityTestResource.ADMIN_PASSWORD);
        assertEquals(302, step1.statusCode());
        assertTrue(step1.header("Location").endsWith("/ui/login/totp"));
        assertNull(step1.cookie(SESSION_COOKIE));
        String challengeCookie = step1.cookie(CHALLENGE_COOKIE);
        assertNotNull(challengeCookie);

        given().redirects().follow(false).cookie(CHALLENGE_COOKIE, challengeCookie)
                .when().get("/ui/dashboard")
                .then()
                .statusCode(302)
                .header("Location", containsString("/ui/login"));

        String loginTotpCode = TotpCodec.generateCodeForStep(secretBytes, baseStep, 6);
        ExtractableResponse<Response> step2 = given().redirects().follow(false)
                .cookie(CHALLENGE_COOKIE, challengeCookie)
                .formParam("code", loginTotpCode)
                .when().post("/ui/login/totp")
                .then()
                .statusCode(302)
                .extract();
        assertTrue(step2.header("Location").endsWith("/ui/dashboard"));
        String sessionAfterTotp = step2.cookie(SESSION_COOKIE);
        assertNotNull(sessionAfterTotp);

        ExtractableResponse<Response> replayStep1 = postPassword(
                SecurityTestResource.ADMIN_USERNAME, SecurityTestResource.ADMIN_PASSWORD);
        String replayChallenge = replayStep1.cookie(CHALLENGE_COOKIE);
        ExtractableResponse<Response> replayAttempt = given().redirects().follow(false)
                .cookie(CHALLENGE_COOKIE, replayChallenge)
                .formParam("code", loginTotpCode)
                .when().post("/ui/login/totp")
                .then()
                .statusCode(302)
                .extract();
        assertTrue(replayAttempt.header("Location").contains("error=1"));
        assertNull(replayAttempt.cookie(SESSION_COOKIE));

        String firstRecovery = recoveryCodes.getFirst();
        ExtractableResponse<Response> recoveryLogin = given().redirects().follow(false)
                .cookie(CHALLENGE_COOKIE, replayChallenge)
                .formParam("code", firstRecovery)
                .when().post("/ui/login/totp")
                .then()
                .statusCode(302)
                .extract();
        assertTrue(recoveryLogin.header("Location").endsWith("/ui/dashboard"));
        String recoverySession = recoveryLogin.cookie(SESSION_COOKIE);
        assertNotNull(recoverySession);

        ExtractableResponse<Response> recoveryReplayStep1 = postPassword(
                SecurityTestResource.ADMIN_USERNAME, SecurityTestResource.ADMIN_PASSWORD);
        ExtractableResponse<Response> recoveryReplay = given().redirects().follow(false)
                .cookie(CHALLENGE_COOKIE, recoveryReplayStep1.cookie(CHALLENGE_COOKIE))
                .formParam("code", firstRecovery)
                .when().post("/ui/login/totp")
                .then()
                .statusCode(302)
                .extract();
        assertTrue(recoveryReplay.header("Location").contains("error=1"));
        assertNull(recoveryReplay.cookie(SESSION_COOKIE));

        ApiKeys.asAdmin()
                .contentType(ContentType.JSON)
                .body("{\"name\":\"stepup-test\",\"roles\":[\"admin\"]}")
                .when().post("/api/v1/api-keys")
                .then()
                .statusCode(403)
                .contentType("application/problem+json")
                .body("type", equalTo("urn:ahem:problem:step-up-required"));

        ApiKeys.asAdmin()
                .when().post("/api/v1/admin/vault/rotate")
                .then()
                .statusCode(403)
                .contentType("application/problem+json")
                .body("type", equalTo("urn:ahem:problem:step-up-required"));

        String stepUpCode = TotpCodec.generateCodeForStep(secretBytes, baseStep + 1, 6);
        Instant futureExpiry = Instant.now().plus(30, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
        ExtractableResponse<Response> createdKey = ApiKeys.asAdmin()
                .header(StepUpGuard.TOTP_HEADER, stepUpCode)
                .contentType(ContentType.JSON)
                .body("{\"name\":\"expiring-key\",\"roles\":[\"approver\"],\"expiresAt\":\"" + futureExpiry + "\"}")
                .when().post("/api/v1/api-keys")
                .then()
                .statusCode(201)
                .body("expiresAt", notNullValue())
                .extract();
        String newKeySecret = createdKey.path("key");

        ApiKeys.withKey(newKeySecret)
                .when().get("/api/v1/info")
                .then()
                .statusCode(200);

        Instant pastExpiry = Instant.now().minus(5, ChronoUnit.MINUTES).truncatedTo(ChronoUnit.SECONDS);
        ApiKeys.asAdmin()
                .contentType(ContentType.JSON)
                .body("{\"name\":\"past-key\",\"roles\":[\"reader\"],\"expiresAt\":\"" + pastExpiry + "\"}")
                .when().post("/api/v1/api-keys")
                .then()
                .statusCode(422);

        given().cookie(SESSION_COOKIE, sessionAfterTotp)
                .when().get("/ui/access")
                .then()
                .statusCode(200)
                .body(containsString("expiring-key"));

        given().cookie(SESSION_COOKIE, sessionAfterTotp)
                .when().get("/ui/security/step-up?returnTo=/ui/security")
                .then()
                .statusCode(200)
                .body(containsString("Confirm your identity"));

        given().cookie(SESSION_COOKIE, sessionAfterTotp)
                .when().get("/ui/audit")
                .then()
                .statusCode(200)
                .body(containsString("TOTP_ENROLLED"))
                .body(containsString("LOGIN_SUCCESS"));

        String securityHtml = given().cookie(SESSION_COOKIE, recoverySession)
                .when().get("/ui/security")
                .then()
                .statusCode(200)
                .extract().asString();
        String securityCsrf = extractSingle(CSRF_PATTERN, securityHtml);

        given().redirects().follow(false)
                .cookie(SESSION_COOKIE, recoverySession)
                .formParam("csrf-token", securityCsrf)
                .when().post("/ui/security/sign-out-everywhere")
                .then()
                .statusCode(303);

        given().redirects().follow(false)
                .cookie(SESSION_COOKIE, sessionAfterTotp)
                .when().get("/ui/dashboard")
                .then()
                .statusCode(302)
                .header("Location", containsString("/ui/login"));

        ExtractableResponse<Response> unknownUser = postPassword("no-such-user", "wrong-password");
        ExtractableResponse<Response> knownWrong1 = postPassword(SecurityTestResource.ADMIN_USERNAME, "wrong-password");
        assertEquals(unknownUser.statusCode(), knownWrong1.statusCode());
        assertEquals(unknownUser.header("Location"), knownWrong1.header("Location"));

        postPassword(SecurityTestResource.ADMIN_USERNAME, "wrong-password");
        postPassword(SecurityTestResource.ADMIN_USERNAME, "wrong-password");

        ExtractableResponse<Response> lockedAttempt = postPassword(
                SecurityTestResource.ADMIN_USERNAME, SecurityTestResource.ADMIN_PASSWORD);
        assertEquals(302, lockedAttempt.statusCode());
        assertTrue(lockedAttempt.header("Location").contains("error=1"));
        String lockedSession = lockedAttempt.cookie(SESSION_COOKIE);
        assertTrue(lockedSession == null || lockedSession.isEmpty());
        String lockedChallenge = lockedAttempt.cookie(CHALLENGE_COOKIE);
        assertTrue(lockedChallenge == null || lockedChallenge.isEmpty());

        ExtractableResponse<Response> fromOtherAddress = given().redirects().follow(false)
                .header("X-Forwarded-For", "203.0.113.77")
                .formParam("j_username", SecurityTestResource.ADMIN_USERNAME)
                .formParam("j_password", SecurityTestResource.ADMIN_PASSWORD)
                .when().post("/ui/j_security_check")
                .then()
                .extract();
        assertTrue(fromOtherAddress.header("Location").endsWith("/ui/login/totp"));

        String auditJson = ApiKeys.asAdmin()
                .when().get("/api/v1/admin/audit?size=100")
                .then()
                .statusCode(200)
                .body(containsString("TOTP_ENROLLED"))
                .body(containsString("LOGIN_SUCCESS"))
                .body(containsString("LOGIN_FAILED"))
                .body(containsString("LOGIN_LOCKED"))
                .body(containsString("SIGN_OUT_EVERYWHERE"))
                .body(containsString("API_KEY_CREATED"))
                .body(not(containsString(SecurityTestResource.ADMIN_PASSWORD)))
                .body(not(containsString(SecurityTestResource.ADMIN_KEY)))
                .body(not(containsString(base32Secret)))
                .body(not(containsString(newKeySecret)))
                .extract().asString();

        for (String code : recoveryCodes) {
            assertFalse(auditJson.contains(code), "Audit log must never contain recovery codes");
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

    private static ExtractableResponse<Response> postPassword(String username, String password) {
        return given().redirects().follow(false)
                .formParam("j_username", username)
                .formParam("j_password", password)
                .when().post("/ui/j_security_check")
                .then()
                .extract();
    }

    private static String extractSingle(Pattern pattern, String html) {
        Matcher matcher = pattern.matcher(html);
        assertTrue(matcher.find(), "Expected pattern " + pattern + " in HTML");
        return matcher.group(1);
    }

    private static List<String> extractAll(Pattern pattern, String html) {
        Matcher matcher = pattern.matcher(html);
        List<String> results = new ArrayList<>();
        while (matcher.find()) {
            results.add(matcher.group(1));
        }
        return results;
    }
}
