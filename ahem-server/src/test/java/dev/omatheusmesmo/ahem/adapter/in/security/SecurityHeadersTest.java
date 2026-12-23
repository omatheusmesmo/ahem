package dev.omatheusmesmo.ahem.adapter.in.security;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.support.ApiKeys;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.response.Response;

@QuarkusTest
class SecurityHeadersTest {

    @Test
    void requestIdOfAClientThatIsNotATrustedProxyIsReplaced() {
        given()
                .header("X-Request-Id", "chosen-by-the-client")
                .header("X-Forwarded-Trusted-Proxy", "true")
                .when().get("/ui/login")
                .then().statusCode(200)
                .header("X-Request-Id", matchesPattern("[0-9a-f-]{36}"));
    }

    @Test
    void restResponseCarriesCommonHeadersAndNoStoreWithoutHsts() {
        ApiKeys.asAdmin()
                .when().get("/api/v1/info")
                .then().statusCode(200)
                .header("X-Content-Type-Options", equalTo("nosniff"))
                .header("Referrer-Policy", equalTo("strict-origin-when-cross-origin"))
                .header("Cross-Origin-Resource-Policy", equalTo("same-origin"))
                .header("Cache-Control", equalTo("no-store"))
                .header("Strict-Transport-Security", nullValue());
    }

    @Test
    void uiPageCarriesTheStrictPolicyAndNoStore() {
        given()
                .when().get("/ui/login")
                .then().statusCode(200)
                .header("X-Frame-Options", equalTo("DENY"))
                .header("X-Content-Type-Options", equalTo("nosniff"))
                .header("Content-Security-Policy", containsString("frame-ancestors 'none'"))
                .header("Cache-Control", equalTo("no-store"));
    }

    @Test
    void staticAssetCarriesNosniffAndPolicyWithoutNoStore() {
        given()
                .when().get("/ui/assets/ahem.css")
                .then().statusCode(200)
                .header("X-Content-Type-Options", equalTo("nosniff"))
                .header("X-Frame-Options", equalTo("DENY"))
                .header("Cache-Control", not(containsString("no-store")));
    }

    @Test
    void errorResponseCarriesTheHeadersToo() {
        given()
                .when().get("/api/v1/info")
                .then().statusCode(401)
                .header("X-Content-Type-Options", equalTo("nosniff"))
                .header("Cache-Control", equalTo("no-store"));
    }

    @Test
    void redirectAfterFailedSignInCarriesTheHeaders() {
        given()
                .formParam("j_username", "headers-" + System.nanoTime())
                .formParam("j_password", "not-the-password")
                .redirects().follow(false)
                .when().post("/ui/j_security_check")
                .then().statusCode(302)
                .header("X-Content-Type-Options", equalTo("nosniff"))
                .header("X-Frame-Options", equalTo("DENY"));
    }

    @Test
    void publicMediaCarriesItsOwnSandboxedPolicyAndNoReferrer() {
        given()
                .when().get("/public/media/not-a-token/slide.png")
                .then()
                .header("X-Content-Type-Options", equalTo("nosniff"))
                .header("Content-Security-Policy", equalTo("default-src 'none'; sandbox"))
                .header("Referrer-Policy", equalTo("no-referrer"))
                .header("Cross-Origin-Resource-Policy", equalTo("cross-origin"));
    }

    @Test
    void deniedHealthPathCarriesTheSameHeadersAsAnyUnknownPath() {
        Response health = given().redirects().follow(false).when().get("/q/health/live");
        Response unknown = given().redirects().follow(false).when().get("/anything-else");
        assertEquals(401, health.statusCode());
        assertEquals(unknown.statusCode(), health.statusCode());
        for (String header : List.of("X-Content-Type-Options", "Referrer-Policy", "Cross-Origin-Resource-Policy",
                "Cache-Control", "Strict-Transport-Security")) {
            assertEquals(unknown.header(header), health.header(header), header);
        }
        assertEquals("nosniff", health.header("X-Content-Type-Options"));
        assertNull(health.header("Strict-Transport-Security"));
    }
}
