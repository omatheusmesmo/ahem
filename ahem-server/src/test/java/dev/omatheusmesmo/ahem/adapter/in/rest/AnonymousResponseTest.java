package dev.omatheusmesmo.ahem.adapter.in.rest;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.anyOf;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;

import org.junit.jupiter.api.Test;

import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
class AnonymousResponseTest {

    @Test
    void anonymousApiRefusalCarriesNoServerBannerVersionOrFrameworkName() {
        given()
                .when().get("/api/v1/info")
                .then().statusCode(401)
                .header("Server", nullValue())
                .body(not(containsString("Quarkus")))
                .body(not(containsString("Vert.x")))
                .body(not(containsString("version")));
    }

    @Test
    void anonymousMetadataResponseCarriesNoVersionOrFrameworkName() {
        given()
                .when().get("/.well-known/oauth-authorization-server")
                .then().statusCode(200)
                .header("Server", nullValue())
                .body(not(containsString("version")))
                .body(not(containsString("Quarkus")));
    }

    @Test
    void anonymousRequestForAnUnknownPathCarriesNoFrameworkName() {
        given()
                .when().get("/no-such-path-for-banner-check")
                .then()
                .statusCode(anyOf(equalTo(401), equalTo(403), equalTo(404)))
                .header("Server", nullValue())
                .body(not(containsString("Quarkus")))
                .body(not(containsString("Vert.x")));
    }
}
