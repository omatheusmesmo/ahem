package dev.omatheusmesmo.ahem.adapter.in.web;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import dev.omatheusmesmo.ahem.application.security.TotpCodec;
import dev.omatheusmesmo.ahem.support.SecurityTestResource;
import io.restassured.response.ExtractableResponse;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;

/**
 * Enrols the admin through the web UI and logs in with recovery codes, the same way the TOTP tests do.
 * Everything goes over HTTP so that the same helpers serve the QuarkusTest and its packaged counterpart.
 */
final class WebStepUpSupport {

    static final String SESSION_COOKIE = "ahem-session";
    static final String CHALLENGE_COOKIE = "ahem-totp-challenge";
    static final String PENDING_ENROLMENT_COOKIE = "ahem-totp-enrolment";
    static final long STEP_UP_WINDOW_MILLIS = 6_000L;

    private static final Pattern CSRF_PATTERN = Pattern.compile("name=\"csrf-token\" value=\"([^\"]+)\"");
    private static final Pattern RETURN_TO_PATTERN = Pattern.compile("name=\"returnTo\" value=\"([^\"]*)\"");
    private static final Pattern SECRET_PATTERN = Pattern.compile("class=\"totp-secret\">([A-Z2-7]+)<");
    private static final Pattern RECOVERY_PATTERN = Pattern
            .compile("<li><code>([A-Z2-9]{4}-[A-Z2-9]{4}-[A-Z2-9]{4})</code></li>");

    private static Enrolment shared;

    private WebStepUpSupport() {
    }

    record Enrolment(byte[] secret, long enrolledStep, Queue<String> recoveryCodes) {

        String nextRecoveryCode() {
            return Objects.requireNonNull(recoveryCodes.poll(), "no recovery code left for this database");
        }
    }

    /**
     * Enrols the admin only when the server still asks for it, so that the classes that share one application and
     * database share one enrolment.
     */
    static synchronized Enrolment enrolOnce() {
        if (postPassword().header("Location").endsWith("/ui/security/totp")) {
            shared = enrol();
        }
        return Objects.requireNonNull(shared, "the admin is enrolled, but not by this test run");
    }

    private static Enrolment enrol() {
        ExtractableResponse<Response> initial = postPassword();
        assertEquals(302, initial.statusCode());
        assertTrue(initial.header("Location").endsWith("/ui/security/totp"));
        String enrolmentSession = initial.cookie(SESSION_COOKIE);

        ExtractableResponse<Response> enrollPage = given().cookie(SESSION_COOKIE, enrolmentSession)
                .when().get("/ui/security/totp")
                .then().statusCode(200)
                .extract();
        String enrollHtml = enrollPage.asString();
        String pendingEnrolment = Objects.requireNonNull(enrollPage.cookie(PENDING_ENROLMENT_COOKIE),
                "the enrolment page issues the pending secret cookie");
        byte[] secret = TotpCodec.decodeBase32(extractSingle(SECRET_PATTERN, enrollHtml));
        String csrf = extractSingle(CSRF_PATTERN, enrollHtml);

        long step = TotpCodec.timeStep(Instant.now());
        String confirmed = given().redirects().follow(false)
                .cookie(SESSION_COOKIE, enrolmentSession)
                .cookie(PENDING_ENROLMENT_COOKIE, pendingEnrolment)
                .formParam("csrf-token", csrf)
                .formParam("code", TotpCodec.generateCodeForStep(secret, step, TotpCodec.DIGITS))
                .when().post("/ui/security/totp/confirm")
                .then().statusCode(200)
                .extract().asString();
        List<String> codes = extractAll(RECOVERY_PATTERN, confirmed);
        assertEquals(10, codes.size());
        return new Enrolment(secret, step, new ConcurrentLinkedQueue<>(codes));
    }

    static ExtractableResponse<Response> postPassword() {
        return given().redirects().follow(false)
                .formParam("j_username", SecurityTestResource.ADMIN_USERNAME)
                .formParam("j_password", SecurityTestResource.ADMIN_PASSWORD)
                .when().post("/ui/j_security_check")
                .then()
                .extract();
    }

    /**
     * Logs in with an unused recovery code. The session gets a fresh TOTP verification at this moment
     * and no time step is consumed, so it can be used for any number of requests within the window.
     */
    static String loginWithRecoveryCode(Enrolment enrolment) {
        String challenge = postPassword().cookie(CHALLENGE_COOKIE);
        ExtractableResponse<Response> response = given().redirects().follow(false)
                .cookie(CHALLENGE_COOKIE, challenge)
                .formParam("code", enrolment.nextRecoveryCode())
                .when().post("/ui/login/totp")
                .then().statusCode(302)
                .extract();
        assertTrue(response.header("Location").endsWith("/ui/dashboard"));
        return response.cookie(SESSION_COOKIE);
    }

    static String csrfFrom(String session, String path) {
        String html = given().cookie(SESSION_COOKIE, session)
                .when().get(path)
                .then().statusCode(200)
                .extract().asString();
        return extractSingle(CSRF_PATTERN, html);
    }

    /**
     * Verifies a TOTP code for the web session. The step is never the enrolment step or an earlier one,
     * and it is at most one step away from the current time, which is the skew the verifier accepts.
     */
    static ExtractableResponse<Response> verifyStepUp(String session, Enrolment enrolment, String returnTo) {
        String csrf = csrfFrom(session, "/ui/security/step-up?returnTo=" + encode(returnTo));
        long step = Math.max(TotpCodec.timeStep(Instant.now()), enrolment.enrolledStep() + 1);
        return given().redirects().follow(false)
                .cookie(SESSION_COOKIE, session)
                .formParam("csrf-token", csrf)
                .formParam("returnTo", returnTo)
                .formParam("code", TotpCodec.generateCodeForStep(enrolment.secret(), step, TotpCodec.DIGITS))
                .when().post("/ui/security/step-up")
                .then()
                .extract();
    }

    /**
     * Returns the target that the step-up page would send the browser to after a successful code. The page
     * renders the value that the server kept from {@code returnTo}, so no TOTP step is spent on this check.
     */
    static String renderedReturnTo(String session, String returnTo) {
        RequestSpecification request = given().cookie(SESSION_COOKIE, session);
        if (returnTo != null) {
            request = request.queryParam("returnTo", returnTo);
        }
        String html = request.when().get("/ui/security/step-up")
                .then().statusCode(200)
                .extract().asString();
        return extractSingle(RETURN_TO_PATTERN, html).replace("&amp;", "&");
    }

    static void assertStepUpPageCarriesOnlyLocalTargets(String session) {
        String dashboard = "/ui/dashboard";
        assertEquals(dashboard, renderedReturnTo(session, "/\\example.com"));
        assertEquals(dashboard, renderedReturnTo(session, "//example.com"));
        assertEquals(dashboard, renderedReturnTo(session, "https://example.com"));
        assertEquals(dashboard, renderedReturnTo(session, "/ui/../api"));
        assertEquals(dashboard, renderedReturnTo(session, "/ui/accounts\r\nSet-Cookie: injected=1"));
        assertEquals(dashboard, renderedReturnTo(session, "/ui/%2e%2e/api"));
        assertEquals(dashboard, renderedReturnTo(session, "/ui/a%5cb"));
        assertEquals(dashboard, renderedReturnTo(session, ""));
        assertEquals(dashboard, renderedReturnTo(session, null));
        assertEquals("/ui/accounts", renderedReturnTo(session, "/ui/accounts"));
        assertEquals("/ui/calendar?series=weekly-blog&month=2027-07#day-1",
                renderedReturnTo(session, "/ui/calendar?series=weekly-blog&month=2027-07#day-1"));
    }

    static void waitPastStepUpWindow() {
        try {
            Thread.sleep(STEP_UP_WINDOW_MILLIS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for the step-up window", interrupted);
        }
    }

    /**
     * The server sends redirects as absolute URLs, so a test compares the path and the raw query only.
     */
    static String pathAndQuery(String location) {
        URI uri = URI.create(location);
        return uri.getRawQuery() == null ? uri.getRawPath() : uri.getRawPath() + "?" + uri.getRawQuery();
    }

    static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    static String extractSingle(Pattern pattern, String html) {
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
