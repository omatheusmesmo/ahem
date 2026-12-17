package io.github.omatheusmesmo.ahem.adapter.in.security;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.endsWith;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import io.github.omatheusmesmo.ahem.support.ApiKeys;
import io.github.omatheusmesmo.ahem.support.SecurityTestResource;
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
                .when().get("/ui/index.html")
                .then()
                .statusCode(302)
                .header("Location", endsWith("/ui/login.html"));

        given()
                .when().get("/ui/login.html")
                .then()
                .statusCode(200)
                .body(containsString("j_security_check"));
    }

    @Test
    void rightPasswordOpensASessionWithAHardenedCookie() {
        ExtractableResponse<Response> login = login(SecurityTestResource.ADMIN_USERNAME,
                SecurityTestResource.ADMIN_PASSWORD);
        Cookie session = login.detailedCookie(SESSION_COOKIE);

        assertTrue(login.header("Location").endsWith("/ui/index.html"));
        assertTrue(session.isHttpOnly());
        assertTrue("Strict".equalsIgnoreCase(session.getSameSite()));

        given().redirects().follow(false).cookie(SESSION_COOKIE, session.getValue())
                .when().get("/ui/index.html")
                .then()
                .statusCode(200)
                .body(containsString("You are signed in"));
    }

    @Test
    void wrongPasswordAndWrongUserNameOpenNoSession() {
        ExtractableResponse<Response> wrongPassword = login(SecurityTestResource.ADMIN_USERNAME, "not-the-password");
        ExtractableResponse<Response> wrongUser = login("root", SecurityTestResource.ADMIN_PASSWORD);

        assertTrue(wrongPassword.header("Location").endsWith("/ui/login.html#error"));
        assertNull(wrongPassword.cookie(SESSION_COOKIE));
        assertTrue(wrongUser.header("Location").endsWith("/ui/login.html#error"));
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
                .when().get("/ui/index.html")
                .then()
                .statusCode(302)
                .header("Location", endsWith("/ui/login.html"));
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
