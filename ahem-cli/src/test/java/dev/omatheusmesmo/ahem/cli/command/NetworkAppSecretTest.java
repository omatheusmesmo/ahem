package dev.omatheusmesmo.ahem.cli.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.cli.CliException;

/** Without the Quarkus launcher, which replaces {@code System.in}: see {@link HashPasswordCommandTest}. */
class NetworkAppSecretTest {

    @Test
    void onlyTheFirstLineOfStandardInputIsTheSecret() throws CliException {
        assertEquals("made-up", new NetworkAppsSetCommand().readSecret(null, input("made-up\r\nrest\n")));
    }

    @Test
    void anEmptyOrOverlongSecretIsRefusedWithoutEchoingIt() {
        NetworkAppsSetCommand command = new NetworkAppsSetCommand();
        String overlong = "a".repeat(3000);

        assertThrows(CliException.class, () -> command.readSecret(null, input("\n")));
        CliException refused = assertThrows(CliException.class, () -> command.readSecret(null, input(overlong)));

        assertFalse(refused.detail().contains(overlong), refused::detail);
    }

    private static InputStream input(String text) {
        return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
    }
}
