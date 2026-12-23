package dev.omatheusmesmo.ahem.adapter.in.problem;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.util.UUID;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.support.CapturedLog;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
class ProblemLogTest {

    @Test
    void outsideARequestEachFailureGetsAnIdOfItsOwn() {
        CapturedLog log = CapturedLog.open();
        try {
            String first = write("/api/v1/info", "first");
            String second = write("/api/v1/info", "second");

            assertNotEquals(first, second);
            assertEquals(first, UUID.fromString(first).toString());
            assertEquals("first", line(log, first).get("reason"));
        } finally {
            log.close();
        }
    }

    @Test
    void userTextCannotStartALineAndTokensAreMasked() {
        CapturedLog log = CapturedLog.open();
        try {
            String errorId = write("public/media/secret-token/photo.jpg?code=secret-code",
                    "a\r\nstatus=200 " + (char) 0x2028 + (char) 0x202e + "b");

            CapturedLog.Line line = line(log, errorId);
            assertEquals("/public/media/[redacted]/photo.jpg?[redacted]", line.get("path"));
            assertEquals("a  status=200   b", line.get("reason"));
            assertEquals("request problem", line.message());
        } finally {
            log.close();
        }
    }

    private static String write(String path, String reason) {
        return ProblemLog.write(404, "about:blank", path, reason, null, null);
    }

    private static CapturedLog.Line line(CapturedLog log, String errorId) {
        return log.events(ProblemLog.EVENT, "requestId", errorId).getFirst();
    }
}
