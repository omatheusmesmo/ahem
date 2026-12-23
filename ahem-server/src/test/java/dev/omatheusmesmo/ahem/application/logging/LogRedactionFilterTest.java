package dev.omatheusmesmo.ahem.application.logging;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.PrintWriter;
import java.io.StringWriter;

import org.jboss.logmanager.ExtLogRecord;
import org.jboss.logmanager.Level;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class LogRedactionFilterTest {

    private final LogRedactionFilter filter = new LogRedactionFilter();

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            key ahm_abcdefgh12345678 used                              | key ahm_[redacted] used
            Authorization: Bearer abcdefghijklmnop1234                 | Authorization: Bearer [redacted]
            HTTP Request to /oauth/callback/x?code=abc&state=def failed | HTTP Request to /oauth/callback/x?[redacted] failed
            GET /public/media/abc.def/photo.jpg                        | GET /public/media/[redacted]/photo.jpg
            {"refresh_token":"abc","expires_in":60}                    | {"refresh_token":"[redacted]","expires_in":60}
            jdbc:postgresql://db/ahem password=hunter2                 | jdbc:postgresql://db/ahem password=[redacted]
            https://user:pass@proxy.example/path                       | https://[redacted]@proxy.example/path
            jwt eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxIn0.abc-DEF done      | jwt [redacted] done
            """)
    void credentialsAreMasked(String message, String expected) {
        assertEquals(expected, filtered(message, null).getFormattedMessage());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Basic authentication is not supported",
            "select p from Publication p where p.id = ?1 and p.version = ?2",
            "credential api-key:00000000-0000-0000-0000-000000000001",
            "Status code: 400, state PUBLISHING"
    })
    void ordinaryTextIsKept(String message) {
        assertEquals(message, filtered(message, null).getFormattedMessage());
    }

    @Test
    void parametersOfAFormattedMessageAreMasked() {
        ExtLogRecord record = new ExtLogRecord(Level.INFO, "Calling %s", ExtLogRecord.FormatStyle.PRINTF, "test");
        record.setParameters(new Object[] { "https://api.example.test/upload?signature=abc" });

        filter.isLoggable(record);

        assertEquals("Calling https://api.example.test/upload?[redacted]", record.getFormattedMessage());
    }

    @Test
    void exceptionKeepsItsTraceAndCausesWithoutTheCredential() {
        IllegalStateException cause = new IllegalStateException("password=hunter2");
        RuntimeException failure = new RuntimeException("Could not connect", cause);
        failure.addSuppressed(new IllegalArgumentException("token ahm_abcdefgh12345678"));

        Throwable logged = filtered("Failed", failure).getThrown();

        StringWriter trace = new StringWriter();
        logged.printStackTrace(new PrintWriter(trace));
        assertFalse(trace.toString().contains("hunter2"));
        assertFalse(trace.toString().contains("abcdefgh12345678"));
        assertTrue(trace.toString().contains("java.lang.IllegalStateException: password=[redacted]"));
        assertArrayEquals(failure.getStackTrace(), logged.getStackTrace());
    }

    @Test
    void exceptionWithoutACredentialIsNotTouched() {
        RuntimeException failure = new RuntimeException("Could not connect", new IllegalStateException("closed"));

        assertSame(failure, filtered("Failed", failure).getThrown());
    }

    private ExtLogRecord filtered(String message, Throwable thrown) {
        ExtLogRecord record = new ExtLogRecord(Level.INFO, message, ExtLogRecord.FormatStyle.NO_FORMAT, "test");
        record.setThrown(thrown);
        assertTrue(filter.isLoggable(record));
        return record;
    }
}
