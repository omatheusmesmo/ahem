package dev.omatheusmesmo.ahem.adapter.in.web;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.support.SecurityTestResource;
import io.quarkus.test.junit.QuarkusIntegrationTest;

@QuarkusIntegrationTest
class PublicationWebIT {

    private static final String SESSION_COOKIE = "ahem-session";

    @Test
    void publicationsListLoadsInNativeImage() {
        String session = given().redirects().follow(false)
                .formParam("j_username", SecurityTestResource.ADMIN_USERNAME)
                .formParam("j_password", SecurityTestResource.ADMIN_PASSWORD)
                .when().post("/ui/j_security_check")
                .then().statusCode(302)
                .extract().cookie(SESSION_COOKIE);

        given().cookie(SESSION_COOKIE, session)
                .when().get("/ui/publications")
                .then()
                .statusCode(200)
                .body(containsString("Publications"));
    }
}
