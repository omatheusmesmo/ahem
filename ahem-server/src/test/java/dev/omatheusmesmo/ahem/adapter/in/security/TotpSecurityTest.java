package dev.omatheusmesmo.ahem.adapter.in.security;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.notNullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;

import dev.omatheusmesmo.ahem.application.security.TotpCodec;
import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.QrSvgReader;
import dev.omatheusmesmo.ahem.support.SecurityTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.restassured.http.ContentType;
import io.restassured.response.ExtractableResponse;
import io.restassured.response.Response;

/**
 * Lifecycle of the TOTP second factor with {@code ahem.security.totp.required=true}. The seeded admin is the only
 * user and no HTTP call resets TOTP, so the methods run in {@link Order} sequence and share state through static
 * fields. Each method assumes the methods before it ran; the ordering is inherited by the integration subclass.
 */
@QuarkusTest
@TestProfile(TotpRequiredTestProfile.class)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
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

    private static String enrolmentSession;
    private static String siblingSession;
    private static String enrollPending;
    private static String enrollCsrf;
    private static String base32Secret;
    private static byte[] activeSecret;
    private static long baseStep;
    private static String enrolledSession;
    private static List<String> recoveryCodes = List.of();
    private static String sessionAfterTotp;
    private static String recoverySession;
    private static String newKeySecret;
    private static String replacementSourceSession;
    private static String replacementBase32;
    private static byte[] replacementSecret;
    private static String confirmedPending;
    private static String replacedSession;
    private static List<String> replacementRecoveryCodes = List.of();
    private static String sessionAfterReplacement;
    private static String rateLimitedPending;
    private static String rateLimitedBase32;

    @Test
    @Order(0)
    void anAdministratorWithoutASecondFactorCannotInvite() {
        String email = "no-second-factor-" + UUID.randomUUID() + "@example.org";

        ApiKeys.asAdmin()
                .contentType(ContentType.JSON)
                .body("{\"email\":\"" + email + "\",\"role\":\"reader\"}")
                .when().post("/api/v1/admin/invitations")
                .then()
                .statusCode(403)
                .body("type", equalTo("urn:ahem:problem:second-factor-required"));

        ApiKeys.asAdmin()
                .when().get("/api/v1/admin/invitations?size=100")
                .then()
                .statusCode(200)
                .body(not(containsString(email)));
    }

    @Test
    @Order(1)
    void firstEnrolmentRedirectsFromDashboardAndKeepsPendingSecretInSealedCookie() {
        ExtractableResponse<Response> initialLogin = postPassword(
                SecurityTestResource.ADMIN_USERNAME, SecurityTestResource.ADMIN_PASSWORD);
        assertEquals(302, initialLogin.statusCode());
        assertTrue(initialLogin.header("Location").endsWith("/ui/security/totp"));
        enrolmentSession = initialLogin.cookie(SESSION_COOKIE);
        assertNotNull(enrolmentSession);

        given().redirects().follow(false).cookie(SESSION_COOKIE, enrolmentSession)
                .when().get("/ui/dashboard")
                .then()
                .statusCode(302)
                .header("Location", containsString("/ui/security/totp"));

        ExtractableResponse<Response> siblingLogin = postPassword(
                SecurityTestResource.ADMIN_USERNAME, SecurityTestResource.ADMIN_PASSWORD);
        assertTrue(siblingLogin.header("Location").endsWith("/ui/security/totp"));
        siblingSession = siblingLogin.cookie(SESSION_COOKIE);
        assertNotNull(siblingSession, "A second sign-in before the first enrolment gets its own session");

        ExtractableResponse<Response> enrollPage = given().cookie(SESSION_COOKIE, enrolmentSession)
                .when().get("/ui/security/totp")
                .then()
                .statusCode(200)
                .body(containsString("<svg "))
                .body(containsString("totp-secret"))
                .extract();
        String enrollHtml = enrollPage.asString();
        enrollPending = enrollPage.cookie(PENDING_COOKIE);
        assertNotNull(enrollPending, "First enrolment keeps the pending secret in a sealed cookie");
        enrollCsrf = extractSingle(CSRF_PATTERN, enrollHtml);
        base32Secret = extractSingle(SECRET_PATTERN, enrollHtml);
        activeSecret = TotpCodec.decodeBase32(base32Secret);
        assertEquals(TotpCodec.otpauthUri("Ahem", SecurityTestResource.ADMIN_USERNAME, base32Secret),
                QrSvgReader.decode(enrollHtml));
        baseStep = stableTotpStep();
    }

    @Test
    @Order(2)
    void firstEnrolmentConfirmTurnsOnTwoFactorReissuesSessionAndSignsOutEarlierSessions() {
        ExtractableResponse<Response> confirmed = given().redirects().follow(false)
                .cookie(SESSION_COOKIE, enrolmentSession)
                .cookie(PENDING_COOKIE, enrollPending)
                .formParam("csrf-token", enrollCsrf)
                .formParam("code", codeFor(activeSecret, baseStep - 1))
                .when().post("/ui/security/totp/confirm")
                .then()
                .statusCode(200)
                .extract();

        recoveryCodes = extractAll(RECOVERY_PATTERN, confirmed.asString());
        assertEquals(10, recoveryCodes.size());
        enrolledSession = confirmed.cookie(SESSION_COOKIE);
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

        given().redirects().follow(false).cookie(SESSION_COOKIE, siblingSession)
                .when().get("/ui/dashboard")
                .then()
                .statusCode(302)
                .header("Location", containsString("/ui/login"));
    }

    @Test
    @Order(3)
    void enrolledEnrolmentPageIssuesNoPendingSecretAndShowsNoSecret() {
        ExtractableResponse<Response> enrolledPage = given().cookie(SESSION_COOKIE, enrolledSession)
                .when().get(TOTP_PATH)
                .then()
                .statusCode(200)
                .body(containsString("Replace authenticator app"))
                .body(not(containsString("totp-secret")))
                .extract();
        assertTrue(isCleared(enrolledPage.cookie(PENDING_COOKIE)),
                "A GET for an enrolled user never creates a pending secret");
    }

    @Test
    @Order(4)
    void staleStepUpConfirmIsRedirectedToStepUpAndChangesNothing() {
        String freshSession = stepUpWithRecoveryCode(enrolledSession, recoveryCodes.get(1));
        String pending = beginReplacement(freshSession);
        String pendingBase32 = pendingSecret(freshSession, pending);
        String replacementCode = codeFor(TotpCodec.decodeBase32(pendingBase32), baseStep);

        sleepPastStepUpWindow();
        ExtractableResponse<Response> stale = confirmReplacement(freshSession, pending, replacementCode);
        assertEquals(303, stale.statusCode());
        assertTrue(stale.header("Location").contains("/ui/security/step-up"),
                "Confirming a replacement without a fresh step-up asks for one");
        assertNull(stale.cookie(SESSION_COOKIE), "A refused confirm reissues no session");

        stepUpWithRecoveryCode(freshSession, recoveryCodes.get(2));
    }

    @Test
    @Order(5)
    void oldAuthenticatorStillLogsInAfterEnrolmentPageAndRefusedStaleConfirm() {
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

        ExtractableResponse<Response> step2 = given().redirects().follow(false)
                .cookie(CHALLENGE_COOKIE, challengeCookie)
                .formParam("code", codeFor(activeSecret, baseStep))
                .when().post("/ui/login/totp")
                .then()
                .statusCode(302)
                .extract();
        assertTrue(step2.header("Location").endsWith("/ui/dashboard"));
        sessionAfterTotp = step2.cookie(SESSION_COOKIE);
        assertNotNull(sessionAfterTotp);
    }

    @Test
    @Order(6)
    void loginRejectsReplayedTotpCodeAndAcceptsEachRecoveryCodeOnce() {
        ExtractableResponse<Response> replayStep1 = postPassword(
                SecurityTestResource.ADMIN_USERNAME, SecurityTestResource.ADMIN_PASSWORD);
        String replayChallenge = replayStep1.cookie(CHALLENGE_COOKIE);
        ExtractableResponse<Response> replayAttempt = given().redirects().follow(false)
                .cookie(CHALLENGE_COOKIE, replayChallenge)
                .formParam("code", codeFor(activeSecret, baseStep))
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
        recoverySession = recoveryLogin.cookie(SESSION_COOKIE);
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
    }

    @Test
    @Order(7)
    void replacementStartWithoutFreshStepUpRedirectsAndIssuesNoPendingSecret() {
        sleepPastStepUpWindow();
        ExtractableResponse<Response> refused = beginReplacementResponse(recoverySession);
        assertEquals(303, refused.statusCode());
        assertTrue(refused.header("Location").contains("/ui/security/step-up"),
                "Starting a replacement without a fresh step-up asks for one");
        assertTrue(isCleared(refused.cookie(PENDING_COOKIE)), "A refused start issues no pending secret");
        assertNoSecretOnPage(recoverySession);
    }

    @Test
    @Order(8)
    void abandonedReplacementStartUsesNewSecretAndLeavesRecoveryCodesValid() {
        String session1 = stepUpWithRecoveryCode(recoverySession, recoveryCodes.get(3));
        String abandonedPending = beginReplacement(session1);
        String abandonedBase32 = pendingSecret(session1, abandonedPending);
        assertNotEquals(base32Secret, abandonedBase32, "A replacement uses a new secret");

        stepUpWithRecoveryCode(session1, recoveryCodes.get(4));
    }

    @Test
    @Order(9)
    void abandonedReplacementKeepsPreviousTotpSecretAcceptedForRestStepUp() {
        ApiKeys.asAdmin()
                .when().delete("/api/v1/admin/users/" + UUID.randomUUID())
                .then()
                .statusCode(403)
                .body("type", equalTo("urn:ahem:problem:step-up-required"));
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

        Instant futureExpiry = Instant.now().plus(30, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
        ExtractableResponse<Response> createdKey = ApiKeys.asAdmin()
                .header(StepUpGuard.TOTP_HEADER, codeFor(activeSecret, baseStep + 1))
                .contentType(ContentType.JSON)
                .body("{\"name\":\"expiring-key\",\"roles\":[\"approver\"],\"expiresAt\":\"" + futureExpiry + "\"}")
                .when().post("/api/v1/api-keys")
                .then()
                .statusCode(201)
                .body("expiresAt", notNullValue())
                .extract();
        newKeySecret = createdKey.path("key");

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
    }

    @Test
    @Order(10)
    void webPagesShowTheCreatedKeyStepUpPromptAndEnrolmentAudit() {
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
    }

    @Test
    @Order(11)
    void confirmWithValidCodeRotatesSecretRecoveryCodesAndSessionVersion() {
        replacementSourceSession = stepUpWithRecoveryCode(sessionAfterTotp, recoveryCodes.get(5));
        confirmedPending = beginReplacement(replacementSourceSession);
        replacementBase32 = pendingSecret(replacementSourceSession, confirmedPending);
        assertNotEquals(base32Secret, replacementBase32, "A replacement uses a new secret");
        replacementSecret = TotpCodec.decodeBase32(replacementBase32);

        ExtractableResponse<Response> sessionAsPending = confirmReplacement(
                replacementSourceSession, replacementSourceSession, "000000");
        assertEquals(303, sessionAsPending.statusCode());
        assertTrue(sessionAsPending.header("Location").endsWith(TOTP_PATH),
                "A session cookie is not accepted as a pending secret");

        ExtractableResponse<Response> wrongCode = confirmReplacement(
                replacementSourceSession, confirmedPending, "000000");
        assertEquals(303, wrongCode.statusCode());
        assertTrue(wrongCode.header("Location").contains("error=1"), "A wrong code confirms nothing");

        ExtractableResponse<Response> confirmed = confirmReplacement(
                replacementSourceSession, confirmedPending, codeFor(replacementSecret, baseStep));
        assertEquals(200, confirmed.statusCode());
        replacementRecoveryCodes = extractAll(RECOVERY_PATTERN, confirmed.asString());
        assertEquals(10, replacementRecoveryCodes.size());
        for (String oldCode : recoveryCodes) {
            assertFalse(replacementRecoveryCodes.contains(oldCode), "Confirming replaces every recovery code");
        }
        replacedSession = confirmed.cookie(SESSION_COOKIE);
        assertNotNull(replacedSession, "Confirming reissues the current session cookie");
        assertTrue(isCleared(confirmed.cookie(PENDING_COOKIE)));
    }

    @Test
    @Order(12)
    void sessionOpenedBeforeConfirmIsSignedOutAndReplacedRecoveryCodeIsRefused() {
        given().redirects().follow(false).cookie(SESSION_COOKIE, replacementSourceSession)
                .when().get("/ui/dashboard")
                .then()
                .statusCode(302)
                .header("Location", containsString("/ui/login"));

        given().cookie(SESSION_COOKIE, replacedSession)
                .when().get("/ui/dashboard")
                .then()
                .statusCode(200);

        ExtractableResponse<Response> oldRecovery = stepUpWithRecoveryCodeResponse(
                replacedSession, recoveryCodes.get(6));
        assertTrue(oldRecovery.header("Location").contains("error=1"), "A replaced recovery code is rejected");
    }

    @Test
    @Order(13)
    void replayOfCopiedPendingCookieAfterConfirmChangesNothing() {
        String session6 = stepUpWithRecoveryCode(replacedSession, replacementRecoveryCodes.get(0));
        ExtractableResponse<Response> replay = confirmReplacement(
                session6, confirmedPending, codeFor(replacementSecret, baseStep));
        assertEquals(303, replay.statusCode());
        assertTrue(replay.header("Location").endsWith(TOTP_PATH));
        assertFalse(replay.header("Location").contains("error"), "A stale pending cookie is dropped, not reported");
        assertNull(replay.cookie(SESSION_COOKIE), "A refused replay reissues no session");

        stepUpWithRecoveryCode(replacedSession, replacementRecoveryCodes.get(1));
    }

    @Test
    @Order(14)
    void replacementPendingKeepsRestStepUpOnTheActiveAuthenticator() {
        sessionAfterReplacement = stepUpWithRecoveryCode(replacedSession, replacementRecoveryCodes.get(2));
        rateLimitedPending = beginReplacement(sessionAfterReplacement);
        rateLimitedBase32 = pendingSecret(sessionAfterReplacement, rateLimitedPending);

        ApiKeys.asAdmin()
                .contentType(ContentType.JSON)
                .body("{\"name\":\"pending-replacement\",\"roles\":[\"approver\"]}")
                .when().post("/api/v1/api-keys")
                .then()
                .statusCode(403)
                .body("type", equalTo("urn:ahem:problem:step-up-required"));

        ApiKeys.asAdmin()
                .header(StepUpGuard.TOTP_HEADER, codeFor(activeSecret, baseStep + 1))
                .contentType(ContentType.JSON)
                .body("{\"name\":\"old-authenticator\",\"roles\":[\"approver\"]}")
                .when().post("/api/v1/api-keys")
                .then()
                .statusCode(403)
                .body("type", equalTo("urn:ahem:problem:step-up-required"));

        ApiKeys.asAdmin()
                .header(StepUpGuard.TOTP_HEADER, codeFor(TotpCodec.decodeBase32(rateLimitedBase32), baseStep + 1))
                .contentType(ContentType.JSON)
                .body("{\"name\":\"pending-authenticator\",\"roles\":[\"approver\"]}")
                .when().post("/api/v1/api-keys")
                .then()
                .statusCode(403)
                .body("type", equalTo("urn:ahem:problem:step-up-required"));

        ApiKeys.asAdmin()
                .header(StepUpGuard.TOTP_HEADER, codeFor(replacementSecret, baseStep + 1))
                .contentType(ContentType.JSON)
                .body("{\"name\":\"new-authenticator\",\"roles\":[\"approver\"]}")
                .when().post("/api/v1/api-keys")
                .then()
                .statusCode(201);
    }

    @Test
    @Order(15)
    void confirmAttemptsArePerUserRateLimited() {
        int limitedAt = 0;
        for (int attempt = 1; attempt <= 10 && limitedAt == 0; attempt++) {
            ExtractableResponse<Response> attemptResponse = confirmReplacement(
                    sessionAfterReplacement, rateLimitedPending, "000000");
            assertTrue(attemptResponse.statusCode() != 200, "A wrong code never confirms");
            if (attemptResponse.statusCode() == 429) {
                limitedAt = attempt;
                assertTrue(attemptResponse.asString().contains("Too many confirmation attempts"));
            }
        }
        assertTrue(limitedAt > 0, "Confirm attempts are rate limited per user");
    }

    @Test
    @Order(16)
    void signOutEverywhereEndsOtherSessions() {
        String securityHtml = given().cookie(SESSION_COOKIE, sessionAfterReplacement)
                .when().get("/ui/security")
                .then()
                .statusCode(200)
                .extract().asString();
        String securityCsrf = extractSingle(CSRF_PATTERN, securityHtml);

        given().redirects().follow(false)
                .cookie(SESSION_COOKIE, sessionAfterReplacement)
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
    }

    @Test
    @Order(17)
    void wrongPasswordsLockTheAccountAndUnknownUserLooksTheSame() {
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
    }

    @Test
    @Order(18)
    void auditLogRecordsTheEnrolmentLifecycleWithoutSecrets() {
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
                .body(not(containsString(replacementBase32)))
                .body(not(containsString(rateLimitedBase32)))
                .body(not(containsString(newKeySecret)))
                .extract().asString();

        for (String code : recoveryCodes) {
            assertFalse(auditJson.contains(code), "Audit log must never contain recovery codes");
        }
        for (String code : replacementRecoveryCodes) {
            assertFalse(auditJson.contains(code), "Audit log must never contain recovery codes");
        }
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

    private static String codeFor(byte[] secret, long step) {
        return TotpCodec.generateCodeForStep(secret, step, 6);
    }

    private static boolean isCleared(String cookieValue) {
        return cookieValue == null || cookieValue.isEmpty();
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
