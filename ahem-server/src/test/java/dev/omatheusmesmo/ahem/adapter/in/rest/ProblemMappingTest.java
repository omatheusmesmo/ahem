package dev.omatheusmesmo.ahem.adapter.in.rest;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.not;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.support.ApiKeys;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
class ProblemMappingTest {

    private static final String PROBLEM_JSON = "application/problem+json";

    @Test
    void brokenBusinessRuleIsA422WithTheRuleAsDetail() {
        ApiKeys.asAdmin()
                .when().get("/api/v1/probe/domain-rule")
                .then()
                .statusCode(422)
                .contentType(PROBLEM_JSON)
                .body("type", equalTo("urn:ahem:problem:rule-violated"))
                .body("title", equalTo("Business rule violated"))
                .body("status", equalTo(422))
                .body("detail", equalTo("A publication needs a scheduled time before it can be scheduled"))
                .body("instance", equalTo("/api/v1/probe/domain-rule"));
    }

    @Test
    void illegalStatusTransitionIsA409() {
        ApiKeys.asAdmin()
                .when().get("/api/v1/probe/illegal-transition")
                .then()
                .statusCode(409)
                .contentType(PROBLEM_JSON)
                .body("title", equalTo("Status change not allowed"))
                .body("detail", equalTo("A publication cannot go from PUBLISHED to DRAFT"));
    }

    @Test
    void optimisticLockConflictIsA409() {
        ApiKeys.asAdmin()
                .when().get("/api/v1/probe/concurrent-update")
                .then()
                .statusCode(409)
                .contentType(PROBLEM_JSON)
                .body("title", equalTo("Changed by someone else"))
                .body("detail", containsString(ProbeResource.RECORD.toString()));
    }

    @Test
    void unknownPathUnderTheApiIsA404Problem() {
        ApiKeys.asAdmin()
                .when().get("/api/v1/nothing-here")
                .then()
                .statusCode(404)
                .contentType(PROBLEM_JSON)
                .body("status", equalTo(404))
                .body("instance", equalTo("/api/v1/nothing-here"));
    }

    @Test
    void unexpectedFailureIsA500ThatLeaksNothing() {
        ApiKeys.asAdmin()
                .when().get("/api/v1/probe/unexpected")
                .then()
                .statusCode(500)
                .contentType(PROBLEM_JSON)
                .body("status", equalTo(500))
                .body("title", equalTo("Internal Server Error"))
                .body(not(containsString("hunter2")))
                .body(not(containsString("IllegalStateException")))
                .body(not(containsString("ProbeResource")));
    }
}
