package dev.omatheusmesmo.ahem.cli.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;

import org.aesh.command.CommandResult;
import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Session;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
class AhemCommandFailureTest {

    private static final String KEY = "made-up-key-of-this-test";

    @Test
    void anErrorThrownByACommandIsAnErrorDocumentWithoutAStackTrace() {
        String printed = run(false);

        assertTrue(printed.contains("\"title\":\"Unexpected CLI error\""), printed);
        assertTrue(printed.contains("java.lang.AssertionError"), printed);
        assertFalse(printed.contains("\tat "), printed);
        assertFalse(printed.contains(KEY), printed);
    }

    @Test
    void verboseAddsTheStackTraceWithTheKeyMasked() {
        String printed = run(true);

        assertTrue(printed.contains("\tat "), printed);
        assertFalse(printed.contains(KEY), printed);
    }

    private static String run(boolean verbose) {
        GlobalOptions options = new GlobalOptions();
        options.server = "http://127.0.0.1:1";
        options.apiKey = KEY;
        options.verbose = verbose;
        AhemCommand command = new AhemCommand() {
            @Override
            protected GlobalOptions options() {
                return options;
            }

            @Override
            protected void run(Session session) throws CliException {
                throw new AssertionError("failed with " + session.settings().apiKey());
            }
        };
        PrintStream original = System.err;
        ByteArrayOutputStream captured = new ByteArrayOutputStream();
        System.setErr(new PrintStream(captured, true, StandardCharsets.UTF_8));
        try {
            assertEquals(CommandResult.valueOf(CliException.FAILURE), command.execute(null));
        } finally {
            System.setErr(original);
        }
        return captured.toString(StandardCharsets.UTF_8);
    }
}
