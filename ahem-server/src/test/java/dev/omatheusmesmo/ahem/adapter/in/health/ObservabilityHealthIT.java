package dev.omatheusmesmo.ahem.adapter.in.health;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.notNullValue;

import org.junit.jupiter.api.Test;

import io.quarkus.test.junit.QuarkusIntegrationTest;

@QuarkusIntegrationTest
class ObservabilityHealthIT {

    @Test
    void packagedServerExposesReadinessLivenessAndHealthGroups() {
        given()
                .when().get("/q/health/ready")
                .then()
                .statusCode(200)
                .body("status", equalTo("UP"))
                .body("checks.find { it.name == 'Media root writable' }.status", equalTo("UP"))
                .body("checks.find { it.name == 'Vault key' }.status", equalTo("UP"))
                .body("checks.find { it.name == 'Vault key' }.data.activeVersion", notNullValue());

        given()
                .when().get("/q/health/live")
                .then()
                .statusCode(200)
                .body("status", equalTo("UP"))
                .body("checks.find { it.name == 'Dispatcher heartbeat' }.status", equalTo("UP"));

        given()
                .when().get("/q/health/group/accounts")
                .then()
                .statusCode(200)
                .body("status", equalTo("UP"));

        given()
                .when().get("/q/health/group/networks")
                .then()
                .statusCode(200)
                .body("status", equalTo("UP"))
                .body("checks.find { it.name == 'Network circuit breakers' }.data.x", equalTo("CLOSED"));
    }
}
