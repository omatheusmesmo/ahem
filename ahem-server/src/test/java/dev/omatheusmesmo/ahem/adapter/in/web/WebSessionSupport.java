package dev.omatheusmesmo.ahem.adapter.in.web;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import dev.omatheusmesmo.ahem.support.SecurityTestResource;

/**
 * Signs the admin in without a second factor and finds sessions on the security page. A session is told apart from
 * the others in the shared database by the user agent it signed in with.
 */
final class WebSessionSupport {

    static final String SESSION_COOKIE = "ahem-session";

    private static final Pattern ROW = Pattern.compile("<tr>(.*?)</tr>", Pattern.DOTALL);
    private static final Pattern ACTION = Pattern.compile("/ui/security/sessions/([0-9a-f-]{36})/sign-out");

    private WebSessionSupport() {
    }

    static String signIn(String userAgent) {
        return given().redirects().follow(false)
                .header("User-Agent", userAgent)
                .formParam("j_username", SecurityTestResource.ADMIN_USERNAME)
                .formParam("j_password", SecurityTestResource.ADMIN_PASSWORD)
                .when().post("/ui/j_security_check")
                .then().statusCode(302)
                .extract().cookie(SESSION_COOKIE);
    }

    static String sessionId(String viewer, String userAgent) {
        String html = given().cookie(SESSION_COOKIE, viewer)
                .when().get("/ui/security")
                .then().statusCode(200)
                .extract().asString();
        Matcher rows = ROW.matcher(html);
        while (rows.find()) {
            Matcher action = ACTION.matcher(rows.group(1));
            if (rows.group(1).contains(userAgent) && action.find()) {
                return action.group(1);
            }
        }
        throw new AssertionError("No session row for " + userAgent);
    }

    static void assertSignedIn(String session) {
        given().redirects().follow(false)
                .cookie(SESSION_COOKIE, session)
                .when().get("/ui/dashboard")
                .then().statusCode(200);
    }

    static void assertSignedOut(String session) {
        String location = given().redirects().follow(false)
                .cookie(SESSION_COOKIE, session)
                .when().get("/ui/dashboard")
                .then().statusCode(302)
                .extract().header("Location");
        assertTrue(location.contains("/ui/login"), location);
    }
}
