package dev.omatheusmesmo.ahem.cli;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import org.aesh.command.invocation.CommandInvocation;
import org.aesh.command.settings.SettingsBuilder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

class InteractiveHistoryTest {

    @Test
    @Timeout(value = 30, unit = TimeUnit.SECONDS)
    void aLineWithAnAuthenticatorCodeIsNeverRecorded(@TempDir Path directory) throws IOException {
        Path file = directory.resolve("history");
        String typed = "plain line\nfirst --totp 123456\nsecond --totp=654321\nexit\n";

        AhemCli.console(file, SettingsBuilder.<CommandInvocation> builder()
                .inputStream(new ByteArrayInputStream(typed.getBytes(StandardCharsets.UTF_8)))
                .outputStream(new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8)))
                .start();

        String written = Files.readString(file);
        assertTrue(written.contains("plain line"), written);
        assertFalse(written.contains("123456"), written);
        assertFalse(written.contains("654321"), written);
    }
}
