package dev.omatheusmesmo.ahem.adapter.in.web;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.endsWith;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.support.SecurityTestResource;
import io.quarkus.test.junit.QuarkusIntegrationTest;

@QuarkusIntegrationTest
class DashboardWebIT {

    private static final String SESSION_COOKIE = "ahem-session";

    @Test
    void loginReachesDashboardInNativeImage() {
        String session = given().redirects().follow(false)
                .formParam("j_username", SecurityTestResource.ADMIN_USERNAME)
                .formParam("j_password", SecurityTestResource.ADMIN_PASSWORD)
                .when().post("/ui/j_security_check")
                .then().statusCode(302)
                .extract().cookie(SESSION_COOKIE);

        given().cookie(SESSION_COOKIE, session)
                .when().get("/ui/dashboard")
                .then()
                .statusCode(200)
                .body(containsString("Dashboard"))
                .body(containsString("Publications by status"));
    }

    @Test
    void anonymousDashboardRedirectsToLogin() {
        given().redirects().follow(false)
                .when().get("/ui/dashboard")
                .then()
                .statusCode(302)
                .header("Location", endsWith("/ui/login"));
    }
}
