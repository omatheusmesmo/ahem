package dev.omatheusmesmo.ahem.adapter.in.rest;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.emptyString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;

import java.net.URL;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.support.ApiKeys;
import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
class InfoResourceTest {

    @TestHTTPResource(value = "/health/live", management = true)
    URL liveness;

    @TestHTTPResource(value = "/health/ready", management = true)
    URL readiness;

    @Test
    void infoReturnsNameVersionAndBuildTimeAsJson() {
        ApiKeys.asAdmin()
                .when().get("/api/v1/info")
                .then()
                .statusCode(200)
                .contentType("application/json")
                .body("name", equalTo("ahem"))
                .body("version", not(emptyString()))
                .body("buildTime", matchesPattern("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}Z"))
                .body("commit", not(emptyString()))
                .body("sourceUrl", equalTo("https://github.com/omatheusmesmo/ahem"));
    }

    @Test
    void healthEndpointReportsUp() {
        given()
                .when().get(liveness)
                .then()
                .statusCode(200)
                .body("status", equalTo("UP"));
    }

    @Test
    void readinessEndpointReportsUp() {
        given()
                .when().get(readiness)
                .then()
                .statusCode(200)
                .body("status", equalTo("UP"));
    }
}
