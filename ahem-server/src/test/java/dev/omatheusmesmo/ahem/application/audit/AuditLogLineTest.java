package dev.omatheusmesmo.ahem.application.audit;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import jakarta.inject.Inject;

import org.jboss.logging.MDC;
import org.jboss.logmanager.ExtLogRecord;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.domain.AuditEvent;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
class AuditLogLineTest {

    private final Logger category = Logger.getLogger("ahem.audit");
    private final CapturingHandler handler = new CapturingHandler();

    @Inject
    AuditService audit;

    @BeforeEach
    void capture() {
        category.addHandler(handler);
    }

    @AfterEach
    void release() {
        category.removeHandler(handler);
    }

    @Test
    void everyEventIsOneLineWithItsFieldsAndNoLineBreaksFromTheActor() {
        String suffix = UUID.randomUUID().toString();

        AuditEvent event = audit.record("eve\n\u2028forged-" + suffix, "web", "LOGIN_LOCKED", "password", "DENIED",
                "203.0.113.9");

        Map<String, String> fields = handler.lineOf(event.id().toString());
        assertEquals("eve  forged-" + suffix, fields.get("actor"));
        assertEquals("web", fields.get("actorType"));
        assertEquals("LOGIN_LOCKED", fields.get("action"));
        assertEquals("password", fields.get("target"));
        assertEquals("DENIED", fields.get("outcome"));
        assertEquals("203.0.113.9", fields.get("clientAddress"));
        assertNull(MDC.get("actor"), "The fields must not stick to later log lines");
    }

    @Test
    void userNameThatMatchesNoAccountIsNotWritten() {
        String typed = "typed-into-the-wrong-field-" + UUID.randomUUID();

        given().redirects().follow(false)
                .formParam("j_username", typed)
                .formParam("j_password", "wrong")
                .when().post("/ui/j_security_check")
                .then()
                .statusCode(302);

        assertFalse(handler.lines.stream().anyMatch(line -> line.containsValue(typed)));
        assertEquals(1, handler.lines.stream()
                .filter(line -> "LOGIN_FAILED".equals(line.get("action")) && "unverified".equals(line.get("actor")))
                .count());
    }

    private static final class CapturingHandler extends Handler {

        private final List<Map<String, String>> lines = new CopyOnWriteArrayList<>();

        @Override
        public void publish(LogRecord record) {
            if (record instanceof ExtLogRecord extended) {
                lines.add(extended.getMdcCopy());
            }
        }

        @Override
        public void flush() {
        }

        @Override
        public void close() {
        }

        Map<String, String> lineOf(String eventId) {
            return lines.stream()
                    .filter(line -> eventId.equals(line.get("eventId")))
                    .findFirst()
                    .orElseThrow();
        }
    }
}
