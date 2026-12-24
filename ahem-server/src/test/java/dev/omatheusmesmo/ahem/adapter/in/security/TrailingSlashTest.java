package dev.omatheusmesmo.ahem.adapter.in.security;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.equalTo;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
class TrailingSlashTest {

    @ParameterizedTest
    @ValueSource(strings = { "/ui/j_security_check/", "/ui/login/totp/", "/ui/invitation/", "/ui/invitation/confirm/",
            "/oauth/token/", "/oauth/register/", "/oauth/revoke/" })
    void aCredentialEndpointHasNoSecondSpellingThatSkipsItsLimits(String path) {
        given().redirects().follow(false)
                .formParam("grant_type", "none")
                .when().post(path)
                .then()
                .statusCode(404)
                .contentType("application/problem+json")
                .body("status", equalTo(404));
    }

    @Test
    void aReadIsSentToThePathWithoutTheSlashAndKeepsItsQuery() {
        given().redirects().follow(false)
                .when().get("/ui/login/?error=1")
                .then()
                .statusCode(308)
                .header("Location", equalTo("/ui/login?error=1"));
    }

    @Test
    void severalSlashesNeverNameAnotherHost() {
        given().redirects().follow(false).urlEncodingEnabled(false)
                .when().get("//example.org//")
                .then()
                .statusCode(308)
                .header("Location", equalTo("/example.org"));
    }

    @Test
    void theBareAddressIsLeftAlone() {
        given().redirects().follow(false)
                .when().get("/")
                .then()
                .statusCode(303)
                .header("Location", endsWith("/ui/dashboard"));
    }
}
