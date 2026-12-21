package dev.omatheusmesmo.ahem.adapter.in.health;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;

import java.net.URL;
import java.util.Map;

import org.junit.jupiter.api.Test;

import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;

@QuarkusTest
@TestProfile(ReadinessTest.NoGatewayNetworkProfile.class)
class ReadinessTest {

    @TestHTTPResource(value = "/health/ready", management = true)
    URL readiness;

    @Test
    void databaseIsReportedUpAfterTheMigrationsRan() {
        given()
                .when().get(readiness)
                .then()
                .statusCode(200)
                .body("checks.find { it.name == 'Database connections health check' }.status", equalTo("UP"));
    }

    @Test
    void wallClockSlotIsConvertedWithTheTimeZoneRulesOfTheExecutable() {
        given()
                .when().get(readiness)
                .then()
                .statusCode(200)
                .body("checks.find { it.name == 'Time zone data' }.status", equalTo("UP"))
                .body("checks.find { it.name == 'Time zone data' }.data.zone", equalTo("America/Sao_Paulo"))
                .body("checks.find { it.name == 'Time zone data' }.data.instant", equalTo("2026-07-01T12:00:00Z"));
    }

    @Test
    void publicMediaGatewayIsReadyWhenNoNetworkNeedsIt() {
        given()
                .when().get(readiness)
                .then()
                .statusCode(200)
                .body("checks.find { it.name == 'Public media gateway' }.status", equalTo("UP"))
                .body("checks.find { it.name == 'Public media gateway' }.data.networks", equalTo(""))
                .body("checks.find { it.name == 'Public media gateway' }.data.https", equalTo(false));
    }

    public static final class NoGatewayNetworkProfile implements QuarkusTestProfile {

        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of(
                    "ahem.networks.instagram.enabled", "false",
                    "ahem.public-base-url", "http://localhost:8080");
        }
    }
}
