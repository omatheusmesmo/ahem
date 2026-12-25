package dev.omatheusmesmo.ahem.application.logging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class LogTextTest {

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            LinkedIn API error (HTTP 422): duplicate post      | LinkedIn API error (HTTP 422): duplicate post
            HTTP 500: {"message":"x","email":"a@example.test"} | HTTP 500: [body left out]
            HTTP 502 <html><body>Bad gateway</body></html>     | HTTP 502 [body left out]
            failed for https://api.example.test/v1/a/b?c=d now | failed for https://api.example.test/[redacted] now
            Missing publication 6d4c012d-cab7-4f2c-8209-5c3c37954a9a | Missing publication 6d4c012d-cab7-4f2c-8209-5c3c37954a9a
            value AQXdSP_W41_UPs5ioT_t8HESyODB4FqbkJ8LrV_5mff4gPODzOYR refused | value [redacted] refused
            """)
    void textOfAProviderKeepsTheReasonOnly(String text, String expected) {
        assertEquals(expected, LogText.freeText(text));
    }

    @Test
    void anUploadTicketIsMaskedInLogsAndInProblemInstances() {
        assertEquals("PUT /public/uploads/[redacted] failed", LogText.redact("PUT /public/uploads/abc.def failed"));
        assertEquals("/public/uploads/redacted", LogText.maskUploadTicket("/public/uploads/abc.def"));
        assertEquals("public/uploads/redacted", LogText.maskUploadTicket("public/uploads/abc.def"));
        assertEquals("/public/media/abc", LogText.maskUploadTicket("/public/media/abc"));
    }

    @Test
    void longTextIsCutAndStaysFast() {
        String hostile = "?".repeat(200_000) + "password=".repeat(10_000);

        assertTrue(LogText.freeText(hostile).length() <= 303);
    }

    @Test
    void aStoredReasonIsOneBoundedLineWithoutCredentials() {
        String reason = LogText.storedReason("Refused {field}\nbearer abcdefghijklmnopqrstuvwxyz "
                + "word ".repeat(2000));

        assertTrue(reason.startsWith("Refused {field} bearer [redacted] word"), reason);
        assertTrue(reason.length() <= 1003);
    }
}
