package dev.omatheusmesmo.ahem.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

import io.hyperfoil.tools.jjq.mapper.JqMapper;

/**
 * The commands that have no failure handling of their own rely on the last net of the application.
 */
class AhemCliFailureTest {

    @Test
    void anErrorOfHashPasswordIsAnErrorDocumentWithoutAStackTrace() {
        InputStream original = System.in;
        System.setIn(new InputStream() {
            @Override
            public int read() {
                throw new AssertionError("standard input broke");
            }
        });
        try {
            assertReported(run("admin", "hash-password", "--stdin"), "standard input broke");
        } finally {
            System.setIn(original);
        }
    }

    @Test
    void anErrorOfCompletionIsAnErrorDocumentWithoutAStackTrace() {
        PrintStream original = System.out;
        System.setOut(new PrintStream(new OutputStream() {
            @Override
            public void write(int value) {
                throw new AssertionError("standard output broke");
            }
        }, true, StandardCharsets.UTF_8));
        try {
            assertReported(run("completion", "bash"), "standard output broke");
        } finally {
            System.setOut(original);
        }
    }

    private static void assertReported(String printed, String cause) {
        assertTrue(printed.contains("\"title\":\"Unexpected CLI error\""), printed);
        assertTrue(printed.contains(cause), printed);
        assertFalse(printed.contains("\tat "), printed);
    }

    private static String run(String... args) {
        PrintStream original = System.err;
        ByteArrayOutputStream captured = new ByteArrayOutputStream();
        System.setErr(new PrintStream(captured, true, StandardCharsets.UTF_8));
        try {
            assertEquals(CliException.FAILURE, new AhemCli(null, JqMapper.create()).run(args));
        } finally {
            System.setErr(original);
        }
        return captured.toString(StandardCharsets.UTF_8);
    }
}
