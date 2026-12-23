package dev.omatheusmesmo.ahem.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.function.UnaryOperator;

import org.junit.jupiter.api.Test;

import io.hyperfoil.tools.jjq.mapper.JqMapper;

class CliFailuresTest {

    private static final String KEY = "ahm_" + "made_up";

    @Test
    void anErrorBecomesAnErrorDocumentWithoutAStackTrace() {
        String printed = report(new UnsatisfiedLinkError("no library"), false, UnaryOperator.identity());

        assertTrue(printed.contains("\"title\":\"Unexpected CLI error\""), printed);
        assertTrue(printed.contains("java.lang.UnsatisfiedLinkError: no library"), printed);
        assertFalse(printed.contains("\tat "), printed);
    }

    @Test
    void verbosePrintsTheStackTraceWithCredentialsMasked() {
        String printed = report(new IllegalStateException("refused Bearer " + KEY + " and proxy-value"), true,
                text -> text.replace("proxy-value", "****"));

        assertTrue(printed.contains("\tat "), printed);
        assertFalse(printed.contains(KEY), printed);
        assertFalse(printed.contains("proxy-value"), printed);
    }

    private static String report(Throwable failure, boolean verbose, UnaryOperator<String> redact) {
        PrintStream original = System.err;
        ByteArrayOutputStream captured = new ByteArrayOutputStream();
        System.setErr(new PrintStream(captured, true, StandardCharsets.UTF_8));
        try {
            CliOutput output = new CliOutput(JqMapper.create(), false, false);
            assertEquals(CliException.FAILURE, CliFailures.report(output, failure, verbose, redact));
        } finally {
            System.setErr(original);
        }
        return captured.toString(StandardCharsets.UTF_8);
    }
}
