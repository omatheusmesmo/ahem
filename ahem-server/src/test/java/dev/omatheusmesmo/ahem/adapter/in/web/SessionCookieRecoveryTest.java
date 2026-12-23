package dev.omatheusmesmo.ahem.adapter.in.web;

import static dev.omatheusmesmo.ahem.adapter.in.web.WebSessionSupport.SESSION_COOKIE;
import static dev.omatheusmesmo.ahem.adapter.in.web.WebSessionSupport.assertSignedIn;
import static dev.omatheusmesmo.ahem.adapter.in.web.WebSessionSupport.signIn;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.endsWith;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import dev.omatheusmesmo.ahem.support.SecurityTestResource;
import dev.omatheusmesmo.ahem.support.TestUsers;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.response.ExtractableResponse;
import io.restassured.response.Response;

/**
 * A session cookie that cannot be used must not lock the browser out of the pages that let it sign in again.
 */
@QuarkusTest
class SessionCookieRecoveryTest {

    private static final String UNREADABLE = "garbage";

    @ParameterizedTest
    @CsvSource({
            "/ui/login, 200",
            "/ui/login?expired=1, 200",
            "/ui/session-expired, 200",
            "/ui/assets/ahem.css, 200",
            "/ui/invitation?token=unknown, 404" })
    void anonymousPagesIgnoreAndRemoveAnUnreadableCookie(String path, int status) {
        ExtractableResponse<Response> response = get(path, UNREADABLE);

        assertEquals(status, response.statusCode());
        assertRemoved(response);
    }

    @Test
    void theSecondFactorPageSendsToSignInOnce() {
        ExtractableResponse<Response> response = get("/ui/login/totp", UNREADABLE);

        assertEquals(302, response.statusCode());
        assertTrue(response.header("Location").endsWith("/ui/login"), response.header("Location"));
        assertRemoved(response);
    }

    @Test
    void aProtectedPageRedirectsOnceToAPageThatRenders() {
        ExtractableResponse<Response> response = get("/ui/dashboard", UNREADABLE);

        assertEquals(302, response.statusCode());
        assertTrue(response.header("Location").endsWith("/ui/login?expired=1"), response.header("Location"));
        assertRemoved(response);
        given().redirects().follow(false)
                .cookie(SESSION_COOKIE, UNREADABLE)
                .when().get("/ui/login?expired=1")
                .then().statusCode(200)
                .body(containsString("j_security_check"));
    }

    @Test
    void theCookieOfASignedOutSessionIsRemovedOnTheSignInPage() {
        String session = signIn("recovery-" + UUID.randomUUID());
        given().redirects().follow(false)
                .cookie(SESSION_COOKIE, session)
                .formParam("csrf-token", TestUsers.csrfOf(session, "/ui/security"))
                .when().post("/ui/logout")
                .then().statusCode(303);

        ExtractableResponse<Response> response = get("/ui/login", session);

        assertEquals(200, response.statusCode());
        assertRemoved(response);
    }

    @Test
    void signingInWorksWhileTheBrowserStillSendsAnUnusableCookie() {
        ExtractableResponse<Response> response = given().redirects().follow(false)
                .cookie(SESSION_COOKIE, UNREADABLE)
                .formParam("j_username", SecurityTestResource.ADMIN_USERNAME)
                .formParam("j_password", SecurityTestResource.ADMIN_PASSWORD)
                .when().post("/ui/j_security_check")
                .then().statusCode(302)
                .header("Location", endsWith("/ui/dashboard"))
                .extract();

        List<String> cookies = sessionCookies(response);
        assertEquals(1, cookies.size(), cookies.toString());
        assertSignedIn(response.cookie(SESSION_COOKIE));
    }

    @Test
    void aCookieSentTwiceNeverRedirectsTheSignInPageToItself() {
        String session = signIn("twice-" + UUID.randomUUID());

        for (String header : List.of(
                SESSION_COOKIE + "=" + UNREADABLE + "; " + SESSION_COOKIE + "=" + UNREADABLE,
                SESSION_COOKIE + "=" + UNREADABLE + "; " + SESSION_COOKIE + "=" + session,
                SESSION_COOKIE + "=" + session + "; " + SESSION_COOKIE + "=" + UNREADABLE)) {
            given().redirects().follow(false)
                    .header("Cookie", header)
                    .when().get("/ui/login")
                    .then().statusCode(200);
        }
    }

    @Test
    void aValidSessionKeepsItsCookie() {
        String session = signIn("kept-" + UUID.randomUUID());

        ExtractableResponse<Response> response = get("/ui/login", session);

        assertEquals(200, response.statusCode());
        assertEquals(List.of(), sessionCookies(response));
    }

    static ExtractableResponse<Response> get(String path, String session) {
        return given().redirects().follow(false)
                .cookie(SESSION_COOKIE, session)
                .when().get(path)
                .then().extract();
    }

    static void assertRemoved(ExtractableResponse<Response> response) {
        List<String> cookies = sessionCookies(response);
        assertEquals(1, cookies.size(), cookies.toString());
        String cookie = cookies.getFirst().toLowerCase();
        assertTrue(cookie.startsWith(SESSION_COOKIE + "=;") || cookie.startsWith(SESSION_COOKIE + "=\"\";"), cookie);
        assertTrue(cookie.contains("max-age=0"), cookie);
        assertTrue(cookie.contains("path=/"), cookie);
        assertTrue(cookie.contains("httponly"), cookie);
        assertTrue(cookie.contains("samesite=strict"), cookie);
    }

    private static List<String> sessionCookies(ExtractableResponse<Response> response) {
        return response.headers().getValues("Set-Cookie").stream()
                .filter(cookie -> cookie.startsWith(SESSION_COOKIE + "="))
                .toList();
    }
}
