package dev.omatheusmesmo.ahem.adapter.in.rest;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.matchesPattern;

import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.support.ApiKeys;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.response.Response;
import io.restassured.response.ValidatableResponse;

/**
 * The errors reachable over HTTP on the packaged application, including those that never reach a
 * resource.
 */
@QuarkusTest
class HttpProblemTest {

    private static final String BLANK = "about:blank";
    private static final String ERROR_ID = "[0-9a-f-]{36}";

    @Test
    void anonymousApiRequestIsA401() {
        problem(given().get("/api/v1/info"), 401, BLANK, "/api/v1/info");
    }

    @Test
    void refusalOfThePathPolicyIsA403() {
        problem(ApiKeys.asAdmin().get("/nothing-allowed-here"), 403, BLANK, "/nothing-allowed-here");
    }

    @Test
    void unknownApiPathIsA404() {
        problem(ApiKeys.asAdmin().get("/api/v1/nothing-here"), 404, BLANK, "/api/v1/nothing-here");
    }

    @Test
    void missingRecordNamesTheRecord() {
        String id = UUID.randomUUID().toString();

        problem(ApiKeys.asAdmin().get("/api/v1/media/" + id), 404, "urn:ahem:problem:resource-not-found",
                "/api/v1/media/" + id)
                .body("detail", containsString(id));
    }

    @Test
    void wrongMethodIsA405() {
        problem(ApiKeys.asAdmin().delete("/api/v1/info"), 405, BLANK, "/api/v1/info");
    }

    @Test
    void wrongContentTypeIsA415() {
        problem(ApiKeys.asAdmin().contentType("text/plain").body("slug").post("/api/v1/series"), 415, BLANK,
                "/api/v1/series");
    }

    @Test
    void oversizedBodyIsA413() {
        String body = "{\"slug\":\"" + "a".repeat(2_000_000) + "\"}";

        problem(ApiKeys.asAdmin().contentType("application/json").body(body).post("/api/v1/series"), 413, BLANK,
                "/api/v1/series");
    }

    @Test
    void brokenFieldRulesAreListed() {
        problem(ApiKeys.asAdmin().contentType("application/json").body(Map.of()).post("/api/v1/series"), 400,
                "urn:ahem:problem:invalid-request", "/api/v1/series")
                .body("violations.field", hasItem("slug"));
    }

    private static ValidatableResponse problem(Response response, int status, String type, String instance) {
        return response.then()
                .statusCode(status)
                .contentType("application/problem+json")
                .body("type", equalTo(type))
                .body("status", equalTo(status))
                .body("instance", equalTo(instance))
                .body("errorId", matchesPattern(ERROR_ID));
    }
}
