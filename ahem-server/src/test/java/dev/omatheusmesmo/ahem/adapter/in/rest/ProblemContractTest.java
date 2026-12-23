package dev.omatheusmesmo.ahem.adapter.in.rest;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import dev.omatheusmesmo.ahem.adapter.in.problem.ProblemType;
import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.CapturedLog;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.response.ValidatableResponse;

@QuarkusTest
class ProblemContractTest {

    private CapturedLog log;

    @BeforeEach
    void openLog() {
        log = CapturedLog.open();
    }

    @AfterEach
    void closeLog() {
        log.close();
    }

    @ParameterizedTest
    @EnumSource(mode = EnumSource.Mode.EXCLUDE, names = { "CSRF_TOKEN_INVALID", "INVALID_REQUEST", "PROXY_ASSERTION_REFUSED",
            "PROXY_ASSERTION_UNAVAILABLE" })
    void eachMapperAnswersItsTypeUnderALoggedErrorId(ProblemType type) {
        String path = "/api/v1/probe/problem/" + type.name();

        ValidatableResponse response = ApiKeys.asAdmin().when().get(path).then()
                .statusCode(type.status())
                .contentType("application/problem+json")
                .body("type", equalTo(type.uri().toString()))
                .body("title", equalTo(type.title()))
                .body("status", equalTo(type.status()))
                .body("instance", equalTo(path));

        CapturedLog.Line logged = assertLogged(response);
        assertEquals(type.uri().toString(), logged.get("problemType"));
        assertEquals(path, logged.get("path"));
    }

    @Test
    void anUnexpectedExceptionLeaksNothingAndIsLoggedWithItsCauseAndNoCredential() {
        ValidatableResponse response = ApiKeys.asAdmin().when().get("/api/v1/probe/unexpected").then()
                .statusCode(500)
                .body("detail", containsString("errorId"))
                .body(not(containsString("hunter2")))
                .body(not(containsString("IllegalStateException")));

        CapturedLog.Line line = assertLogged(response);
        assertEquals("ERROR", line.level());
        String logged = line.thrown();
        assertTrue(logged.contains(IllegalStateException.class.getName()), logged);
        assertTrue(logged.contains("jdbc:postgresql://db.internal/ahem"), logged);
        assertFalse(logged.contains("hunter2"), logged);
    }

    private CapturedLog.Line assertLogged(ValidatableResponse response) {
        String errorId = response.extract().path("errorId");
        assertEquals(errorId, UUID.fromString(errorId).toString());
        assertEquals(response.extract().header("X-Request-Id"), errorId);
        List<CapturedLog.Line> matching = log.events("request.problem", "requestId", errorId);
        assertEquals(1, matching.size(), "one log line for " + errorId);
        return matching.getFirst();
    }
}
