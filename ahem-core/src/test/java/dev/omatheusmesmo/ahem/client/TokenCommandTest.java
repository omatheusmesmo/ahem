package dev.omatheusmesmo.ahem.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class TokenCommandTest {

    private static final String HEADER = "cf-access-token";

    @Test
    void passesArgumentsVerbatimWithoutAShell() {
        ProxyCredentials credentials = credentials(null, "/bin/echo", "$(id);`id`");

        assertEquals("$(id);`id`", credentials.headers().get(HEADER).reveal());
    }

    @Test
    void runsTheCommandOnceAndAgainOnlyAfterTheTokenExpires(@TempDir Path dir) throws IOException {
        Path script = Files.writeString(dir.resolve("token.sh"), """
                n=$(cat "$1" 2>/dev/null || echo 0)
                n=$((n + 1))
                echo "$n" > "$1"
                echo "token-$n"
                """);
        ProxyCredentials credentials = credentials(null, "/bin/sh", script.toString(),
                dir.resolve("runs").toString());

        Map<String, Secret> first = credentials.headers();
        assertEquals("token-1", first.get(HEADER).reveal());
        assertEquals("token-1", credentials.headers().get(HEADER).reveal());

        assertTrue(credentials.expire(first));
        assertEquals("token-2", credentials.headers().get(HEADER).reveal());

        assertTrue(credentials.expire(first));
        assertEquals("token-2", credentials.headers().get(HEADER).reveal());
    }

    @Test
    void aFailureDoesNotEchoWhatTheCommandPrinted() {
        ProxyCredentials credentials = credentials(null, "/bin/sh", "-c",
                "echo leaked-out; echo leaked-err >&2; exit 3");

        ProxyTokenException failure = assertThrows(ProxyTokenException.class, credentials::headers);

        assertTrue(failure.getMessage().contains("status 3"), failure.getMessage());
        assertFalse(failure.getMessage().contains("leaked"), failure.getMessage());
    }

    @Test
    void outputOfMoreThanOneLineIsRefused() {
        ProxyCredentials credentials = credentials(null, "/bin/sh", "-c", "echo first-line; echo second-line");

        ProxyTokenException failure = assertThrows(ProxyTokenException.class, credentials::headers);

        assertFalse(failure.getMessage().contains("first-line"), failure.getMessage());
    }

    @Test
    void outputIsBounded() {
        ProxyCredentials credentials = credentials(null, "/bin/sh", "-c", "head -c 100000 /dev/zero | tr '\\0' a");

        ProxyTokenException failure = assertThrows(ProxyTokenException.class, credentials::headers);

        assertTrue(failure.getMessage().contains("more than"), failure.getMessage());
    }

    @Test
    void aSlowCommandIsStopped() {
        ProxyCredentials credentials = credentials(Duration.ofSeconds(1), "/bin/sleep", "30");

        ProxyTokenException failure = assertThrows(ProxyTokenException.class, credentials::headers);

        assertTrue(failure.getMessage().contains("did not finish"), failure.getMessage());
    }

    @Test
    void theProgramMustBeAnAbsolutePath() {
        assertThrows(ProxyConfigurationException.class, () -> credentials(null, "cloudflared", "access"));
        assertThrows(ProxyConfigurationException.class, () -> credentials(null, "./token.sh"));
        assertThrows(ProxyConfigurationException.class, () -> credentials(Duration.ofHours(1), "/bin/echo", "x"));
    }

    private static ProxyCredentials credentials(Duration timeout, String... command) {
        return ProxyCredentials.load(List.of(), new TokenCommandSpec(HEADER, List.of(command), timeout),
                name -> null);
    }
}
