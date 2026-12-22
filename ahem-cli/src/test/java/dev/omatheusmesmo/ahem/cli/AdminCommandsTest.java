package dev.omatheusmesmo.ahem.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import io.hyperfoil.tools.jjq.mapper.JqMapper;
import io.quarkus.test.junit.main.LaunchResult;
import io.quarkus.test.junit.main.QuarkusMainLauncher;
import io.quarkus.test.junit.main.QuarkusMainTest;

/**
 * Launches only the paths that end before standard input is read. Reading it is covered by
 * {@code HashPasswordCommandTest}, because the launcher of a {@code @QuarkusMainTest} replaces {@code System.in}.
 */
@QuarkusMainTest
class AdminCommandsTest {

    private static final JqMapper MAPPER = JqMapper.create();

    record ErrorOutput(boolean error, int status, String title, String detail) {
    }

    @Test
    void minLengthBelowTwentyIsAUsageErrorNotAWeakerPolicy(QuarkusMainLauncher launcher) {
        LaunchResult result = launcher.launch("admin", "hash-password", "--stdin", "--min-length", "12");

        assertEquals(2, result.exitCode());
        assertEquals("", result.getOutput());
        ErrorOutput error = MAPPER.fromJson(result.getErrorOutput(), ErrorOutput.class);
        assertEquals("Usage error", error.title());
        assertTrue(error.detail().contains("--min-length"), error::detail);
        assertFalse(result.getErrorOutput().contains("\tat "), result::getErrorOutput);
    }

    @Test
    void withoutStdinAndWithoutATerminalTheCommandSaysWhatToPass(QuarkusMainLauncher launcher) {
        LaunchResult result = launcher.launch("admin", "hash-password");

        assertEquals(2, result.exitCode());
        assertEquals("", result.getOutput());
        assertTrue(MAPPER.fromJson(result.getErrorOutput(), ErrorOutput.class).detail().contains("--stdin"));
    }
}
