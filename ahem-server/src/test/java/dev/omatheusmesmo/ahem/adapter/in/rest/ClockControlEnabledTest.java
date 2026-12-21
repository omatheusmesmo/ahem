package dev.omatheusmesmo.ahem.adapter.in.rest;

import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.notNullValue;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;

import jakarta.inject.Inject;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.domain.Roles;
import dev.omatheusmesmo.ahem.support.ApiKeys;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;

@QuarkusTest
@TestProfile(ClockControlEnabledTest.EnabledProfile.class)
class ClockControlEnabledTest {

    @Inject
    Clock clock;

    @AfterEach
    void resetClock() {
        ApiKeys.asAdmin()
                .when().post("/api/v1/test/clock/reset")
                .then()
                .statusCode(200);
    }

    @Test
    void adminCanAdvanceAndResetClock() {
        Instant before = clock.instant();

        ApiKeys.asAdmin()
                .when().get("/api/v1/test/clock")
                .then()
                .statusCode(200)
                .body("offset", equalTo("PT0S"))
                .body("now", notNullValue());

        ApiKeys.asAdmin()
                .contentType("application/json")
                .body("{\"duration\":\"PT2H\"}")
                .when().post("/api/v1/test/clock/advance")
                .then()
                .statusCode(200)
                .body("offset", equalTo("PT2H"));

        Instant afterTwoHours = clock.instant();
        Duration elapsed = Duration.between(before, afterTwoHours);
        assertTrue(elapsed.compareTo(Duration.ofHours(2)) >= 0
                && elapsed.compareTo(Duration.ofHours(2).plusMinutes(1)) < 0);

        ApiKeys.asAdmin()
                .contentType("application/json")
                .body("{\"seconds\":300}")
                .when().post("/api/v1/test/clock/advance")
                .then()
                .statusCode(200)
                .body("offset", equalTo("PT2H5M"));

        ApiKeys.asAdmin()
                .when().post("/api/v1/test/clock/reset")
                .then()
                .statusCode(200)
                .body("offset", equalTo("PT0S"));
    }

    @Test
    void nonAdminIsForbiddenAndInvalidDurationIsRejected() {
        String editorKey = ApiKeys.secretWith(Roles.EDITOR);
        ApiKeys.withKey(editorKey)
                .contentType("application/json")
                .body("{\"duration\":\"PT1H\"}")
                .when().post("/api/v1/test/clock/advance")
                .then()
                .statusCode(403);

        ApiKeys.asAdmin()
                .contentType("application/json")
                .body("{\"duration\":\"not-a-duration\"}")
                .when().post("/api/v1/test/clock/advance")
                .then()
                .statusCode(422);
    }

    public static final class EnabledProfile implements QuarkusTestProfile {

        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of("ahem.test.clock-control.enabled", "true");
        }
    }
}
