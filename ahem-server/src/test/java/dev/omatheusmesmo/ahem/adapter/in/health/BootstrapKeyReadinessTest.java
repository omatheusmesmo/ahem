package dev.omatheusmesmo.ahem.adapter.in.health;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.support.ApiKeys;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
class BootstrapKeyReadinessTest {

    @Test
    void readinessListsTheBootstrapKeyCheckAsUpEvenWhileItLingers() {
        ApiKeys.create("reader");

        given()
                .when().get("/q/health/ready")
                .then().statusCode(200)
                .body("status", equalTo("UP"))
                .body("checks.name", hasItem(BootstrapKeyHealthCheck.NAME));
    }
}
