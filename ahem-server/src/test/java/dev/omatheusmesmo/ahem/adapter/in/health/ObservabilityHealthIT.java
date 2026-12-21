package dev.omatheusmesmo.ahem.adapter.in.health;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.notNullValue;

import java.net.URL;

import org.junit.jupiter.api.Test;

import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusIntegrationTest;

@QuarkusIntegrationTest
class ObservabilityHealthIT {

    @TestHTTPResource(value = "/health/ready", management = true)
    URL readiness;

    @TestHTTPResource(value = "/health/live", management = true)
    URL liveness;

    @TestHTTPResource(value = "/health/group/accounts", management = true)
    URL accountsGroup;

    @TestHTTPResource(value = "/health/group/networks", management = true)
    URL networksGroup;

    @Test
    void packagedServerExposesReadinessLivenessAndHealthGroupsOnTheManagementInterface() {
        given()
                .when().get(readiness)
                .then()
                .statusCode(200)
                .body("status", equalTo("UP"))
                .body("checks.find { it.name == 'Media root writable' }.status", equalTo("UP"))
                .body("checks.find { it.name == 'Vault key' }.status", equalTo("UP"))
                .body("checks.find { it.name == 'Vault key' }.data.activeVersion", notNullValue());

        given()
                .when().get(liveness)
                .then()
                .statusCode(200)
                .body("status", equalTo("UP"))
                .body("checks.find { it.name == 'Dispatcher heartbeat' }.status", equalTo("UP"));

        given()
                .when().get(accountsGroup)
                .then()
                .statusCode(200)
                .body("status", equalTo("UP"));

        given()
                .when().get(networksGroup)
                .then()
                .statusCode(200)
                .body("status", equalTo("UP"))
                .body("checks.find { it.name == 'Network circuit breakers' }.data.x", equalTo("CLOSED"));
    }
}
