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
    private static final String PENDING_COOKIE = "ahem-totp-enrolment";
    private static final String STEP_UP_PATH = "/ui/security/step-up?returnTo=/ui/security/totp";
    private static final String TOTP_PATH = "/ui/security/totp";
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

        ExtractableResponse<Response> enrollPage = given().cookie(SESSION_COOKIE, enrolmentSession)
                .when().get("/ui/security/totp")
                .then()
                .statusCode(200)
                .body(containsString("<svg "))
                .body(containsString("totp-secret"))
                .extract();
        String enrollHtml = enrollPage.asString();
        String enrollPending = enrollPage.cookie(PENDING_COOKIE);
        assertNotNull(enrollPending, "First enrolment keeps the pending secret in a sealed cookie");

        String base32Secret = extractSingle(SECRET_PATTERN, enrollHtml);
        String enrollCsrf = extractSingle(CSRF_PATTERN, enrollHtml);
        byte[] secretBytes = TotpCodec.decodeBase32(base32Secret);

        long baseStep = stableTotpStep();
        String enrollCode = TotpCodec.generateCodeForStep(secretBytes, baseStep - 1, 6);

        ExtractableResponse<Response> confirmed = given().redirects().follow(false)
                .cookie(SESSION_COOKIE, enrolmentSession)
                .cookie(PENDING_COOKIE, enrollPending)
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
        assertTrue(isCleared(confirmed.cookie(PENDING_COOKIE)), "Confirming clears the pending secret cookie");

        given().cookie(SESSION_COOKIE, enrolledSession)
                .when().get("/ui/dashboard")
                .then()
                .statusCode(200);

        given().redirects().follow(false).cookie(SESSION_COOKIE, enrolmentSession)
                .when().get("/ui/dashboard")
                .then()
                .statusCode(302)
                .header("Location", containsString("/ui/login"));

        ExtractableResponse<Response> enrolledPage = given().cookie(SESSION_COOKIE, enrolledSession)
                .when().get("/ui/security/totp")
                .then()
                .statusCode(200)
                .body(containsString("Replace authenticator app"))
                .body(not(containsString("totp-secret")))
                .extract();
        assertTrue(isCleared(enrolledPage.cookie(PENDING_COOKIE)),
                "A GET for an enrolled user never creates a pending secret");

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

        ReplacementOutcome replacement = replaceAuthenticator(recoverySession, recoveryCodes, base32Secret,
                secretBytes, baseStep);

        String securityHtml = given().cookie(SESSION_COOKIE, replacement.session())
                .when().get("/ui/security")
                .then()
                .statusCode(200)
                .extract().asString();
        String securityCsrf = extractSingle(CSRF_PATTERN, securityHtml);

        given().redirects().follow(false)
                .cookie(SESSION_COOKIE, replacement.session())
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
                .body(containsString("TOTP_ENROLMENT_STARTED"))
                .body(containsString("TOTP_REPLACED"))
                .body(containsString("TOTP_ENROLMENT_FAILED"))
                .body(containsString("RATE_LIMITED"))
                .body(not(containsString(SecurityTestResource.ADMIN_PASSWORD)))
                .body(not(containsString(SecurityTestResource.ADMIN_KEY)))
                .body(not(containsString(base32Secret)))
                .body(not(containsString(replacement.base32Secret())))
                .body(not(containsString(replacement.pendingBase32Secret())))
                .body(not(containsString(newKeySecret)))
                .extract().asString();

        for (String code : recoveryCodes) {
            assertFalse(auditJson.contains(code), "Audit log must never contain recovery codes");
        }
        for (String code : replacement.recoveryCodes()) {
            assertFalse(auditJson.contains(code), "Audit log must never contain recovery codes");
        }
    }

    private static ReplacementOutcome replaceAuthenticator(String staleSession, List<String> recoveryCodes,
            String activeBase32, byte[] activeSecret, long baseStep) {
        sleepPastStepUpWindow();
        ExtractableResponse<Response> refused = beginReplacementResponse(staleSession);
        assertEquals(303, refused.statusCode());
        assertTrue(refused.header("Location").contains("/ui/security/step-up"),
                "Starting a replacement without a fresh step-up asks for one");
        assertTrue(isCleared(refused.cookie(PENDING_COOKIE)), "A refused start issues no pending secret");
        assertNoSecretOnPage(staleSession);

        String session1 = stepUpWithRecoveryCode(staleSession, recoveryCodes.get(1));
        String abandonedPending = beginReplacement(session1);
        String abandonedSecret = pendingSecret(session1, abandonedPending);
        assertTrue(!abandonedSecret.equals(activeBase32), "A replacement uses a new secret");

        String session2 = stepUpWithRecoveryCode(session1, recoveryCodes.get(2));
        String pendingA = beginReplacement(session2);
        String replacementBase32 = pendingSecret(session2, pendingA);
        assertTrue(!replacementBase32.equals(activeBase32));
        byte[] replacementSecret = TotpCodec.decodeBase32(replacementBase32);

        String session3 = stepUpWithRecoveryCode(session2, recoveryCodes.get(3));
        ExtractableResponse<Response> sessionAsPending = confirmReplacement(session3, session3, "000000");
        assertEquals(303, sessionAsPending.statusCode());
        assertTrue(sessionAsPending.header("Location").endsWith(TOTP_PATH),
                "A session cookie is not accepted as a pending secret");
        ExtractableResponse<Response> wrongCode = confirmReplacement(session3, pendingA, "000000");
        assertEquals(303, wrongCode.statusCode());
        assertTrue(wrongCode.header("Location").contains("error=1"), "A wrong code confirms nothing");

        String session4 = stepUpWithRecoveryCode(session3, recoveryCodes.get(4));
        String replacementCode = TotpCodec.generateCodeForStep(replacementSecret, baseStep, 6);
        ExtractableResponse<Response> confirmed = confirmReplacement(session4, pendingA, replacementCode);
        assertEquals(200, confirmed.statusCode());
        List<String> newRecoveryCodes = extractAll(RECOVERY_PATTERN, confirmed.asString());
        assertEquals(10, newRecoveryCodes.size());
        for (String oldCode : recoveryCodes) {
            assertFalse(newRecoveryCodes.contains(oldCode), "Confirming replaces every recovery code");
        }
        String session5 = confirmed.cookie(SESSION_COOKIE);
        assertNotNull(session5, "Confirming reissues the current session cookie");
        assertTrue(isCleared(confirmed.cookie(PENDING_COOKIE)));

        given().redirects().follow(false).cookie(SESSION_COOKIE, session4)
                .when().get("/ui/dashboard")
                .then()
                .statusCode(302)
                .header("Location", containsString("/ui/login"));
        given().cookie(SESSION_COOKIE, session5)
                .when().get("/ui/dashboard")
                .then()
                .statusCode(200);

        ExtractableResponse<Response> oldRecovery = stepUpWithRecoveryCodeResponse(session5, recoveryCodes.get(5));
        assertTrue(oldRecovery.header("Location").contains("error=1"), "A replaced recovery code is rejected");

        String session6 = stepUpWithRecoveryCode(session5, newRecoveryCodes.get(0));
        String pendingC = beginReplacement(session6);
        String rateLimitedBase32 = pendingSecret(session6, pendingC);

        ApiKeys.asAdmin()
                .contentType(ContentType.JSON)
                .body("{\"name\":\"pending-replacement\",\"roles\":[\"approver\"]}")
                .when().post("/api/v1/api-keys")
                .then()
                .statusCode(403)
                .body("type", equalTo("urn:ahem:problem:step-up-required"));

        int limitedAt = 0;
        for (int attempt = 1; attempt <= 10 && limitedAt == 0; attempt++) {
            ExtractableResponse<Response> attemptResponse = confirmReplacement(session6, pendingC, "000000");
            assertTrue(attemptResponse.statusCode() != 200, "A wrong code never confirms");
            if (attemptResponse.statusCode() == 429) {
                limitedAt = attempt;
                assertTrue(attemptResponse.asString().contains("Too many confirmation attempts"));
            }
        }
        assertTrue(limitedAt > 0, "Confirm attempts are rate limited per user");

        ApiKeys.asAdmin()
                .header(StepUpGuard.TOTP_HEADER, TotpCodec.generateCodeForStep(activeSecret, baseStep + 1, 6))
                .contentType(ContentType.JSON)
                .body("{\"name\":\"old-authenticator\",\"roles\":[\"approver\"]}")
                .when().post("/api/v1/api-keys")
                .then()
                .statusCode(403)
                .body("type", equalTo("urn:ahem:problem:step-up-required"));

        ApiKeys.asAdmin()
                .header(StepUpGuard.TOTP_HEADER, TotpCodec.generateCodeForStep(replacementSecret, baseStep + 1, 6))
                .contentType(ContentType.JSON)
                .body("{\"name\":\"new-authenticator\",\"roles\":[\"approver\"]}")
                .when().post("/api/v1/api-keys")
                .then()
                .statusCode(201);

        return new ReplacementOutcome(session6, replacementBase32, rateLimitedBase32, newRecoveryCodes);
    }

    private static void sleepPastStepUpWindow() {
        try {
            Thread.sleep(1100L);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private static ExtractableResponse<Response> beginReplacementResponse(String session) {
        return given().redirects().follow(false)
                .cookie(SESSION_COOKIE, session)
                .formParam("csrf-token", csrfToken(session, TOTP_PATH))
                .when().post("/ui/security/totp/replace")
                .then()
                .extract();
    }

    private static String beginReplacement(String session) {
        ExtractableResponse<Response> began = beginReplacementResponse(session);
        assertEquals(303, began.statusCode());
        assertTrue(began.header("Location").endsWith(TOTP_PATH));
        String pending = began.cookie(PENDING_COOKIE);
        assertNotNull(pending, "Starting a replacement issues a pending secret cookie");
        return pending;
    }

    private static String pendingSecret(String session, String pending) {
        String html = given().cookie(SESSION_COOKIE, session).cookie(PENDING_COOKIE, pending)
                .when().get(TOTP_PATH)
                .then()
                .statusCode(200)
                .body(containsString("Replace authenticator"))
                .extract().asString();
        return extractSingle(SECRET_PATTERN, html);
    }

    private static void assertNoSecretOnPage(String session) {
        given().cookie(SESSION_COOKIE, session)
                .when().get(TOTP_PATH)
                .then()
                .statusCode(200)
                .body(not(containsString("totp-secret")));
    }

    private static String stepUpWithRecoveryCode(String session, String recoveryCode) {
        ExtractableResponse<Response> verified = stepUpWithRecoveryCodeResponse(session, recoveryCode);
        assertEquals(303, verified.statusCode());
        assertTrue(verified.header("Location").endsWith(TOTP_PATH));
        String refreshed = verified.cookie(SESSION_COOKIE);
        assertNotNull(refreshed);
        return refreshed;
    }

    private static ExtractableResponse<Response> stepUpWithRecoveryCodeResponse(String session, String recoveryCode) {
        return given().redirects().follow(false)
                .cookie(SESSION_COOKIE, session)
                .formParam("code", recoveryCode)
                .formParam("returnTo", TOTP_PATH)
                .formParam("csrf-token", csrfToken(session, STEP_UP_PATH))
                .when().post("/ui/security/step-up")
                .then()
                .extract();
    }

    private static ExtractableResponse<Response> confirmReplacement(String session, String pending, String code) {
        return given().redirects().follow(false)
                .cookie(SESSION_COOKIE, session)
                .cookie(PENDING_COOKIE, pending)
                .formParam("csrf-token", csrfToken(session, TOTP_PATH))
                .formParam("code", code)
                .when().post("/ui/security/totp/confirm")
                .then()
                .extract();
    }

    private static String csrfToken(String session, String path) {
        String html = given().cookie(SESSION_COOKIE, session)
                .when().get(path)
                .then()
                .statusCode(200)
                .extract().asString();
        return extractSingle(CSRF_PATTERN, html);
    }

    private static boolean isCleared(String cookieValue) {
        return cookieValue == null || cookieValue.isEmpty();
    }

    private record ReplacementOutcome(String session, String base32Secret, String pendingBase32Secret,
            List<String> recoveryCodes) {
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
