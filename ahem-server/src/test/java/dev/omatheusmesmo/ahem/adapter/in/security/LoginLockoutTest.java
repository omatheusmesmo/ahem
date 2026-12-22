package dev.omatheusmesmo.ahem.adapter.in.security;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;

import dev.omatheusmesmo.ahem.application.security.TotpCodec;
import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.SecurityTestResource;
import dev.omatheusmesmo.ahem.support.TotpSteps;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.restassured.http.ContentType;
import io.restassured.response.ExtractableResponse;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;

/**
 * Login lockout over HTTP. The methods form one ordered scenario because the admin account is the only user the HTTP API
 * reaches: it starts without TOTP, enrols it, and is then throttled, locked and unlocked step by step. The lock lasts five
 * seconds, so the scenario pauses after each lock.
 * <p>
 * Each request names its client address in the rightmost X-Forwarded-For value, which {@link LoginLockoutTestProfile}
 * trusts as the value a proxy appends. The leftmost value is ignored, as it is in production.
 */
@QuarkusTest
@TestProfile(LoginLockoutTestProfile.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class LoginLockoutTest {

    private static final String SESSION_COOKIE = "ahem-session";
    private static final String CHALLENGE_COOKIE = "ahem-totp-challenge";
    private static final String FORWARDED_FOR = "X-Forwarded-For";
    private static final String LEFTMOST_CLIENT_VALUE = "198.51.100.1";
    private static final String ADMIN = SecurityTestResource.ADMIN_USERNAME;
    private static final String PASSWORD = SecurityTestResource.ADMIN_PASSWORD;
    private static final String WRONG_PASSWORD = "not-the-password";
    private static final int MAX_ATTEMPTS = 5;
    private static final long LOCK_PAUSE_MILLIS = 5_500L;
    private static final String PASSWORD_REFUSED = "/ui/login?error=1";
    private static final String TOTP_REFUSED = "/ui/login/totp?error=1";
    private static final String STEP_UP_REQUIRED = "urn:ahem:problem:step-up-required";
    private static final String THROTTLED_ADDRESS = "10.10.0.1";
    private static final String OTHER_ADDRESS = "10.10.0.2";
    private static final AtomicInteger ADDRESSES = new AtomicInteger();
    private static final Pattern CSRF_PATTERN = Pattern.compile("name=\"csrf-token\" value=\"([^\"]+)\"");
    private static final Pattern SECRET_PATTERN = Pattern.compile("class=\"totp-secret\">([A-Z2-7]+)<");
    private static final Pattern RECOVERY_PATTERN = Pattern
            .compile("<li><code>([A-Z2-9]{4}-[A-Z2-9]{4}-[A-Z2-9]{4})</code></li>");

    private String enrolmentSession;
    private byte[] secret;
    private List<String> recoveryCodes;
    private String stepUpKey;

    @Test
    @Order(1)
    void passwordFailuresLockAUserWithoutTotpUntilTheLockExpires() {
        stepUpKey = ApiKeys.secretWith("admin");
        for (int attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
            assertPasswordRefused(postPassword(freshAddress(), ADMIN, WRONG_PASSWORD));
        }
        assertPasswordRefused(postPassword(freshAddress(), ADMIN, PASSWORD));

        pauseForLockExpiry();
        assertPasswordRefused(postPassword(freshAddress(), ADMIN, WRONG_PASSWORD));

        ExtractableResponse<Response> enrolment = postPassword(freshAddress(), ADMIN, PASSWORD);
        assertTrue(enrolment.header("Location").endsWith("/ui/security/totp"));
        enrolmentSession = enrolment.cookie(SESSION_COOKIE);
        assertNotNull(enrolmentSession);
    }

    @Test
    @Order(2)
    void totpEnrolmentCompletesForTheAdminUser() {
        ExtractableResponse<Response> enrolment = given().cookie(SESSION_COOKIE, enrolmentSession)
                .when().get("/ui/security/totp")
                .then().statusCode(200)
                .extract();
        String enrolPage = enrolment.asString();
        secret = TotpCodec.decodeBase32(extractSingle(SECRET_PATTERN, enrolPage));
        String csrf = extractSingle(CSRF_PATTERN, enrolPage);
        String pendingEnrolment = enrolment.cookie(WebSessionCodec.PENDING_ENROLMENT_COOKIE);
        assertNotNull(pendingEnrolment);

        ExtractableResponse<Response> confirmed = given().redirects().follow(false)
                .cookie(SESSION_COOKIE, enrolmentSession)
                .cookie(WebSessionCodec.PENDING_ENROLMENT_COOKIE, pendingEnrolment)
                .formParam("csrf-token", csrf)
                .formParam("code", TotpCodec.generateCodeForStep(secret, TotpSteps.previousStep(), 6))
                .when().post("/ui/security/totp/confirm")
                .then().statusCode(200)
                .extract();
        recoveryCodes = extractAll(RECOVERY_PATTERN, confirmed.asString());
        assertEquals(10, recoveryCodes.size());
    }

    @Test
    @Order(3)
    void fiveWrongPasswordsRefuseOnlyTheThrottledAddressForAUserWithTotp() {
        ExtractableResponse<Response> lastWrong = null;
        for (int attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
            lastWrong = postPassword(THROTTLED_ADDRESS, ADMIN, WRONG_PASSWORD);
            assertPasswordRefused(lastWrong);
        }
        ExtractableResponse<Response> throttled = postPassword(THROTTLED_ADDRESS, ADMIN, PASSWORD);
        assertPasswordRefused(throttled);
        assertEquals(lastWrong.header("Location"), throttled.header("Location"));

        ExtractableResponse<Response> unknownUser = postPassword(THROTTLED_ADDRESS, "no-such-user", WRONG_PASSWORD);
        assertEquals(unknownUser.statusCode(), throttled.statusCode());
        assertEquals(unknownUser.header("Location"), throttled.header("Location"));

        ExtractableResponse<Response> fromOtherAddress = postPassword(OTHER_ADDRESS, ADMIN, PASSWORD);
        assertTrue(fromOtherAddress.header("Location").endsWith("/ui/login/totp"));
        assertNotNull(fromOtherAddress.cookie(CHALLENGE_COOKIE));
    }

    @Test
    @Order(4)
    void aThrottleEndsWithItsWindowAndOneFailureStartsAFreshOne() {
        pauseForLockExpiry();
        assertPasswordRefused(postPassword(THROTTLED_ADDRESS, ADMIN, WRONG_PASSWORD));

        ExtractableResponse<Response> afterExpiry = postPassword(THROTTLED_ADDRESS, ADMIN, PASSWORD);
        assertTrue(afterExpiry.header("Location").endsWith("/ui/login/totp"));
    }

    @Test
    @Order(5)
    void fiveWrongTotpCodesLockTheAccountAndARecoveryCodeSignsInAfterExpiry() {
        String challenge = challengeFor(OTHER_ADDRESS);
        for (int attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
            assertTotpRefused(postTotp(challenge, wrongCode()));
        }
        assertTotpRefused(postTotp(challenge, currentCode()));
        assertTotpRefused(postTotp(challenge, recoveryCodes.get(0)));
        assertPasswordRefused(postPassword(freshAddress(), ADMIN, PASSWORD));

        pauseForLockExpiry();
        assertTotpRefused(postTotp(challenge, wrongCode()));
        assertSignedIn(postTotp(challenge, recoveryCodes.get(0)));

        String again = challengeFor(freshAddress());
        for (int attempt = 0; attempt < MAX_ATTEMPTS - 1; attempt++) {
            assertTotpRefused(postTotp(again, wrongCode()));
        }
        assertSignedIn(postTotp(again, recoveryCodes.get(1)));
    }

    @Test
    @Order(6)
    void restStepUpFailuresRefuseOnlyTheirKeyAndNeverLockTheWebLogin() {
        for (int attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
            assertStepUpRequired(createKey(stepUpKey, wrongCode()));
        }
        assertStepUpRequired(createKey(stepUpKey, currentCode()));

        String challenge = challengeFor(freshAddress());
        String session = assertSignedIn(postTotp(challenge, recoveryCodes.get(2)));
        String stepUpPage = given().cookie(SESSION_COOKIE, session)
                .when().get("/ui/security/step-up?returnTo=/ui/security")
                .then().statusCode(200)
                .extract().asString();
        String csrf = extractSingle(CSRF_PATTERN, stepUpPage);
        for (int attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
            ExtractableResponse<Response> rejected = given().redirects().follow(false)
                    .cookie(SESSION_COOKIE, session)
                    .formParam("csrf-token", csrf)
                    .formParam("returnTo", "/ui/security")
                    .formParam("code", wrongCode())
                    .when().post("/ui/security/step-up")
                    .then().extract();
            assertEquals(303, rejected.statusCode());
            assertTrue(rejected.header("Location").contains("error=1"));
        }
        assertPasswordRefused(postPassword(freshAddress(), ADMIN, PASSWORD));

        assertEquals(201, createKey(SecurityTestResource.ADMIN_KEY, currentCode()).statusCode());
    }

    @Test
    @Order(7)
    void theAuditTrailKeepsRecordingFailuresAndLocks() {
        String auditJson = ApiKeys.asAdmin()
                .when().get("/api/v1/admin/audit?size=100")
                .then().statusCode(200)
                .body(containsString("LOGIN_FAILED"))
                .body(containsString("LOGIN_LOCKED"))
                .body(containsString("LOGIN_TOTP_FAILED"))
                .body(containsString("LOGIN_SUCCESS"))
                .body(containsString("STEP_UP_FAILED"))
                .body(containsString("STEP_UP_VERIFIED"))
                .body(not(containsString(PASSWORD)))
                .body(not(containsString(WRONG_PASSWORD)))
                .extract().asString();
        for (String code : recoveryCodes) {
            assertFalse(auditJson.contains(code), "Audit log must never contain recovery codes");
        }
    }

    private String challengeFor(String address) {
        ExtractableResponse<Response> response = postPassword(address, ADMIN, PASSWORD);
        assertTrue(response.header("Location").endsWith("/ui/login/totp"));
        String challenge = response.cookie(CHALLENGE_COOKIE);
        assertNotNull(challenge);
        return challenge;
    }

    private ExtractableResponse<Response> createKey(String key, String totpCode) {
        RequestSpecification request = ApiKeys.withKey(key)
                .contentType(ContentType.JSON)
                .body("{\"name\":\"step-up-" + UUID.randomUUID() + "\",\"roles\":[\"approver\"]}");
        if (totpCode != null) {
            request = request.header(StepUpGuard.TOTP_HEADER, totpCode);
        }
        return request.when().post("/api/v1/api-keys").then().extract();
    }

    private String currentCode() {
        return TotpCodec.generateCodeForStep(secret, TotpCodec.timeStep(Instant.now()), 6);
    }

    private String wrongCode() {
        return TotpCodec.generateCodeForStep(secret, TotpCodec.timeStep(Instant.now()) - 1000L, 6);
    }

    private static ExtractableResponse<Response> postPassword(String address, String username, String password) {
        return given().redirects().follow(false)
                .header(FORWARDED_FOR, forwardedFor(address))
                .formParam("j_username", username)
                .formParam("j_password", password)
                .when().post("/ui/j_security_check")
                .then().extract();
    }

    private static ExtractableResponse<Response> postTotp(String challenge, String code) {
        return given().redirects().follow(false)
                .header(FORWARDED_FOR, forwardedFor(freshAddress()))
                .cookie(CHALLENGE_COOKIE, challenge)
                .formParam("code", code)
                .when().post("/ui/login/totp")
                .then().extract();
    }

    private static void assertPasswordRefused(ExtractableResponse<Response> response) {
        assertEquals(302, response.statusCode());
        assertTrue(response.header("Location").endsWith(PASSWORD_REFUSED));
        assertNoSessionOrChallenge(response);
    }

    private static void assertTotpRefused(ExtractableResponse<Response> response) {
        assertEquals(302, response.statusCode());
        assertTrue(response.header("Location").endsWith(TOTP_REFUSED));
        assertNull(response.cookie(SESSION_COOKIE));
    }

    private static String assertSignedIn(ExtractableResponse<Response> response) {
        assertEquals(302, response.statusCode());
        assertTrue(response.header("Location").endsWith("/ui/dashboard"));
        String session = response.cookie(SESSION_COOKIE);
        assertNotNull(session);
        return session;
    }

    private static void assertStepUpRequired(ExtractableResponse<Response> response) {
        assertEquals(403, response.statusCode());
        assertEquals(STEP_UP_REQUIRED, response.path("type"));
    }

    private static void assertNoSessionOrChallenge(ExtractableResponse<Response> response) {
        assertNull(response.cookie(SESSION_COOKIE));
        String challenge = response.cookie(CHALLENGE_COOKIE);
        assertTrue(challenge == null || challenge.isEmpty());
    }

    private static String forwardedFor(String appendedAddress) {
        return LEFTMOST_CLIENT_VALUE + ", " + appendedAddress;
    }

    private static String freshAddress() {
        int sequence = ADDRESSES.incrementAndGet();
        return "10.20." + (sequence / 256 % 256) + "." + (sequence % 256);
    }

    private static void pauseForLockExpiry() {
        try {
            Thread.sleep(LOCK_PAUSE_MILLIS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for the lock to expire", interrupted);
        }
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
