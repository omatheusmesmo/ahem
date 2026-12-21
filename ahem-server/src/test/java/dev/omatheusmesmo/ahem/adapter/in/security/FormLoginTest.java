package dev.omatheusmesmo.ahem.adapter.in.security;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.endsWith;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.SecurityTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.Cookie;
import io.restassured.response.ExtractableResponse;
import io.restassured.response.Response;

@QuarkusTest
class FormLoginTest {

    private static final String SESSION_COOKIE = "ahem-session";

    @Test
    void webUiRedirectsToTheLoginPageWhichIsPublic() {
        given().redirects().follow(false)
                .when().get("/ui/dashboard")
                .then()
                .statusCode(302)
                .header("Location", endsWith("/ui/login"));

        given()
                .when().get("/ui/login")
                .then()
                .statusCode(200)
                .body(containsString("j_security_check"));
    }

    @Test
    void rightPasswordOpensASessionWithAHardenedCookie() {
        ExtractableResponse<Response> login = login(SecurityTestResource.ADMIN_USERNAME,
                SecurityTestResource.ADMIN_PASSWORD);
        Cookie session = login.detailedCookie(SESSION_COOKIE);

        assertTrue(login.header("Location").endsWith("/ui/dashboard"));
        assertTrue(session.isHttpOnly());
        assertTrue("Strict".equalsIgnoreCase(session.getSameSite()));

        given().redirects().follow(false).cookie(SESSION_COOKIE, session.getValue())
                .when().get("/ui/dashboard")
                .then()
                .statusCode(200)
                .body(containsString("Dashboard"));
    }

    @Test
    void savedRedirectIsFollowedAfterLoginOnlyWhenItIsAUiPathOrTheConsentReturn() {
        assertReturnAfterLogin("/ui/accounts", "/ui/accounts");
        assertReturnAfterLogin("/oauth/authorize?response_type=code&state=abc", "/oauth/authorize");
        assertReturnAfterLogin("/ui/login", "/ui/dashboard");
        assertReturnAfterLogin("//example.com", "/ui/dashboard");
        assertReturnAfterLogin("https://example.com", "/ui/dashboard");
        assertReturnAfterLogin("/ui/../api", "/ui/dashboard");
        assertReturnAfterLogin("/api/v1/info", "/ui/dashboard");
    }

    @Test
    void unencodedConsentReturnIsFollowedAfterLoginWithItsQueryIntact() {
        String consent = "/oauth/authorize?response_type=code&client_id=c"
                + "&redirect_uri=http://127.0.0.1:53682/callback&state=s&code_challenge=x&code_challenge_method=S256";

        URI location = URI.create(loginReturnLocation(consent));

        assertEquals("/oauth/authorize", location.getRawPath());
        assertEquals(consent.substring(consent.indexOf('?') + 1), location.getRawQuery());
    }

    @Test
    void wrongPasswordAndWrongUserNameOpenNoSession() {
        ExtractableResponse<Response> wrongPassword = login(SecurityTestResource.ADMIN_USERNAME, "not-the-password");
        ExtractableResponse<Response> wrongUser = login("root", SecurityTestResource.ADMIN_PASSWORD);

        assertTrue(wrongPassword.header("Location").contains("/ui/login"));
        assertTrue(wrongPassword.header("Location").contains("error"));
        assertNull(wrongPassword.cookie(SESSION_COOKIE));
        assertTrue(wrongUser.header("Location").contains("/ui/login"));
        assertNull(wrongUser.cookie(SESSION_COOKIE));
    }

    @Test
    void sessionCookieDoesNotOpenTheApiAndAnApiKeyDoesNotOpenTheWebUi() {
        String session = login(SecurityTestResource.ADMIN_USERNAME, SecurityTestResource.ADMIN_PASSWORD)
                .cookie(SESSION_COOKIE);

        given().cookie(SESSION_COOKIE, session)
                .when().get("/api/v1/info")
                .then()
                .statusCode(401);

        ApiKeys.asAdmin().redirects().follow(false)
                .when().get("/ui/dashboard")
                .then()
                .statusCode(302)
                .header("Location", endsWith("/ui/login"));
    }

    @Test
    void apiKeyDoesNotCreateAFormSessionCookie() {
        ExtractableResponse<Response> response = ApiKeys.asAdmin()
                .when().get("/api/v1/info")
                .then()
                .statusCode(200)
                .extract();
        assertNull(response.detailedCookie(SESSION_COOKIE));
    }

    private static void assertReturnAfterLogin(String savedRedirect, String expectedPath) {
        String location = loginReturnLocation(savedRedirect);
        assertEquals(expectedPath, URI.create(location).getRawPath());
        assertFalse(location.contains("example.com"));
    }

    private static String loginReturnLocation(String savedRedirect) {
        ExtractableResponse<Response> login = given().redirects().follow(false)
                .cookie(WebSessionCodec.REDIRECT_COOKIE, savedRedirect)
                .formParam("j_username", SecurityTestResource.ADMIN_USERNAME)
                .formParam("j_password", SecurityTestResource.ADMIN_PASSWORD)
                .when().post("/ui/j_security_check")
                .then().statusCode(302)
                .extract();
        return login.header("Location");
    }

    private static ExtractableResponse<Response> login(String username, String password) {
        return given().redirects().follow(false)
                .formParam("j_username", username)
                .formParam("j_password", password)
                .when().post("/ui/j_security_check")
                .then().statusCode(302)
                .extract();
    }
}
