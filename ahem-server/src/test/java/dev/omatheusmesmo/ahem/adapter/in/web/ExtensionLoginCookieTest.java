package dev.omatheusmesmo.ahem.adapter.in.web;

import static dev.omatheusmesmo.ahem.adapter.in.web.PasskeyWebSupport.PAGE;
import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import dev.omatheusmesmo.ahem.support.TestUsers;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;

/** A challenge cookie is sealed like a login cookie of the extension: sent back as one, it must gain nothing. */
@QuarkusTest
@TestProfile(ExtensionLoginCookieProfile.class)
class ExtensionLoginCookieTest {

    private static final String LOGIN_COOKIE = "quarkus-credential";

    @Test
    void isNotAnIdentityOnAPublicPath() {
        String identity = given().cookie(LOGIN_COOKIE, challengeCookie())
                .when().get("/_static/ahem-test-identity")
                .then().statusCode(200)
                .extract().asString();

        assertEquals("anonymous", identity);
    }

    @ParameterizedTest
    @CsvSource({
            "/ui/dashboard, 302",
            "/ui/security, 302",
            "/ui/security/step-up, 302",
            "/api/v1/info, 401",
            "/mcp/anything, 401",
            "/q/openapi, 401",
            "/oauth/authorize, 302"
    })
    void opensNoProtectedSurface(String path, int refusal) {
        given().redirects().follow(false)
                .cookie(LOGIN_COOKIE, challengeCookie())
                .when().get(path)
                .then().statusCode(refusal);
    }

    private static String challengeCookie() {
        String session = TestUsers.create("approver").signIn();
        return PasskeyWebSupport.start(session, TestUsers.csrfOf(session, PAGE)).challengeCookie();
    }
}
