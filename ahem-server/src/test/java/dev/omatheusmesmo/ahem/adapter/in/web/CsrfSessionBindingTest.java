package dev.omatheusmesmo.ahem.adapter.in.web;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.endsWith;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.support.SecurityTestResource;
import io.quarkus.test.junit.QuarkusTest;

/**
 * Signs in with the shared seeded admin and never enrols a second factor: the test database is shared by every test
 * class of the run, and an enrolled user changes sign-in and REST step-up for all of them.
 */
@QuarkusTest
class CsrfSessionBindingTest {

    private static final String SESSION_COOKIE = "ahem-session";
    private static final Pattern CSRF_PATTERN = Pattern.compile("name=\"csrf-token\" value=\"([^\"]+)\"");

    @Test
    void tokenIssuedForOneSessionIsRejectedForAnotherSession() {
        String firstSession = login();
        String secondSession = login();

        String firstToken = extractCsrf(tokenPage(firstSession));
        String secondToken = extractCsrf(tokenPage(secondSession));
        assertNotEquals(firstToken, secondToken);

        given().redirects().follow(false)
                .cookie(SESSION_COOKIE, secondSession)
                .formParam(UiCsrf.FORM_FIELD, firstToken)
                .when().post("/ui/logout")
                .then()
                .statusCode(303)
                .header("Location", endsWith("/ui/error?message=Invalid%20request"));
    }

    private static String tokenPage(String session) {
        return given().cookie(SESSION_COOKIE, session)
                .when().get("/ui/dashboard")
                .then().statusCode(200)
                .extract().asString();
    }

    private static String login() {
        return given().redirects().follow(false)
                .formParam("j_username", SecurityTestResource.ADMIN_USERNAME)
                .formParam("j_password", SecurityTestResource.ADMIN_PASSWORD)
                .when().post("/ui/j_security_check")
                .then().statusCode(302)
                .extract().cookie(SESSION_COOKIE);
    }

    private static String extractCsrf(String html) {
        Matcher matcher = CSRF_PATTERN.matcher(html);
        assertTrue(matcher.find(), "Expected csrf-token input in rendered HTML");
        return matcher.group(1);
    }
}
