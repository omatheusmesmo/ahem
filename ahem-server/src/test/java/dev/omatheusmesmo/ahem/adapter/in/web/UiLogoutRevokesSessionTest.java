package dev.omatheusmesmo.ahem.adapter.in.web;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.support.SecurityTestResource;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
class UiLogoutRevokesSessionTest {

    private static final String SESSION_COOKIE = "ahem-session";
    private static final Pattern CSRF_PATTERN = Pattern.compile("name=\"csrf-token\" value=\"([^\"]+)\"");

    @Test
    void copiedSessionCookieStopsWorkingAfterSignOut() {
        String copied = given().redirects().follow(false)
                .formParam("j_username", SecurityTestResource.ADMIN_USERNAME)
                .formParam("j_password", SecurityTestResource.ADMIN_PASSWORD)
                .when().post("/ui/j_security_check")
                .then().statusCode(302)
                .extract().cookie(SESSION_COOKIE);

        String page = given().cookie(SESSION_COOKIE, copied)
                .when().get("/ui/dashboard")
                .then().statusCode(200)
                .extract().asString();
        Matcher matcher = CSRF_PATTERN.matcher(page);
        assertTrue(matcher.find(), "Expected a csrf-token in the dashboard");

        given().redirects().follow(false)
                .cookie(SESSION_COOKIE, copied)
                .formParam("csrf-token", matcher.group(1))
                .when().post("/ui/logout")
                .then().statusCode(303);

        given().redirects().follow(false)
                .cookie(SESSION_COOKIE, copied)
                .when().get("/ui/dashboard")
                .then().statusCode(not(equalTo(200)));
    }
}
