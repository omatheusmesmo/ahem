package dev.omatheusmesmo.ahem.adapter.in.rest;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import dev.omatheusmesmo.ahem.adapter.in.problem.ProblemLog;
import dev.omatheusmesmo.ahem.adapter.in.problem.ProblemType;
import dev.omatheusmesmo.ahem.support.ApiKeys;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.response.ValidatableResponse;

@QuarkusTest
class ProblemContractTest {

    private final List<LogRecord> records = new CopyOnWriteArrayList<>();
    private final Handler collector = new Handler() {
        @Override
        public void publish(LogRecord entry) {
            records.add(entry);
        }

        @Override
        public void flush() {
            records.clear();
        }

        @Override
        public void close() {
            records.clear();
        }
    };

    @BeforeEach
    void collectProblemLog() {
        Logger.getLogger(ProblemLog.CATEGORY).addHandler(collector);
    }

    @AfterEach
    void stopCollecting() {
        Logger.getLogger(ProblemLog.CATEGORY).removeHandler(collector);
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

        assertLogged(response.extract().path("errorId"));
    }

    @Test
    void anUnexpectedExceptionLeaksNothingAndIsLoggedWithItsCauseAndNoCredential() {
        String errorId = ApiKeys.asAdmin().when().get("/api/v1/probe/unexpected").then()
                .statusCode(500)
                .body("detail", containsString("errorId"))
                .body(not(containsString("hunter2")))
                .body(not(containsString("IllegalStateException")))
                .extract().path("errorId");

        String logged = assertLogged(errorId).getThrown().getMessage();
        assertTrue(logged.contains(IllegalStateException.class.getName()), logged);
        assertTrue(logged.contains("jdbc:postgresql://db.internal/ahem"), logged);
        assertFalse(logged.contains("hunter2"), logged);
    }

    private LogRecord assertLogged(String errorId) {
        assertNotNull(errorId);
        assertEquals(errorId, UUID.fromString(errorId).toString());
        List<LogRecord> matching = records.stream()
                .filter(entry -> entry.getMessage().contains("errorId=" + errorId))
                .toList();
        assertTrue(matching.size() == 1, "one log line for " + errorId);
        return matching.getFirst();
    }
}
