package dev.omatheusmesmo.ahem.adapter.in.rest;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.support.ApiKeys;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
class ClockControlAbsentTest {

    @Test
    void clockControlEndpointsAreAbsentByDefault() {
        ApiKeys.asAdmin()
                .when().get("/api/v1/test/clock")
                .then()
                .statusCode(404);

        ApiKeys.asAdmin()
                .contentType("application/json")
                .body("{\"duration\":\"PT1H\"}")
                .when().post("/api/v1/test/clock/advance")
                .then()
                .statusCode(404);

        ApiKeys.asAdmin()
                .when().post("/api/v1/test/clock/reset")
                .then()
                .statusCode(404);
    }
}
