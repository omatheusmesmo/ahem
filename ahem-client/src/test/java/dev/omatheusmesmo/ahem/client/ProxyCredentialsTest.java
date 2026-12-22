package dev.omatheusmesmo.ahem.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ProxyCredentialsTest {

    private static final UnaryOperator<String> NO_ENVIRONMENT = name -> null;

    @Test
    void readsValuesFromTheEnvironmentAndLetsTheFileVariableWin(@TempDir Path dir) throws IOException {
        Path file = Files.writeString(dir.resolve("secret"), "from-file\r\n");
        Map<String, String> environment = Map.of(
                "PLAIN", "plain-value",
                "BOTH", "ignored",
                "BOTH_FILE", file.toString());

        ProxyCredentials credentials = load(environment::get,
                new HeaderReference("X-Plain", "PLAIN", null),
                new HeaderReference("X-Both", "BOTH", null),
                new HeaderReference("X-File", null, file.toString()));

        Map<String, Secret> headers = credentials.headers();
        assertEquals("plain-value", headers.get("X-Plain").reveal());
        assertEquals("from-file", headers.get("X-Both").reveal());
        assertEquals("from-file", headers.get("X-File").reveal());
        assertFalse(headers.toString().contains("plain-value"));
    }

    @Test
    void namesHeaderVariablesAfterTheHeader() {
        Map<String, String> environment = Map.of(
                "AHEM_PROXY_HEADERS", " CF-Access-Client-Id , CF-Access-Client-Secret",
                "AHEM_PROXY_HEADER_CF_ACCESS_CLIENT_ID", "id-value",
                "AHEM_PROXY_HEADER_CF_ACCESS_CLIENT_SECRET", "secret-value");

        ProxyCredentials credentials = ProxyCredentials.load(ProxyEnvironment.headerReferences(environment::get), null,
                environment::get);

        assertEquals("id-value", credentials.headers().get("CF-Access-Client-Id").reveal());
        assertEquals("secret-value", credentials.headers().get("CF-Access-Client-Secret").reveal());
    }

    @Test
    void refusesHeadersTheClientOwnsAndNamesThatAreNotTokens() {
        for (String name : List.of("Authorization", "authorization", "Host", "Content-Length", "Cookie",
                "X-Ahem-Totp", "Bad Name", "Bad:Name", "Bad\r\nName", "")) {
            assertThrows(ProxyConfigurationException.class,
                    () -> load(variable -> "value", new HeaderReference(name, "V", null)), name);
        }
    }

    @Test
    void refusesValuesWithLineBreaksWithoutEchoingThem(@TempDir Path dir) throws IOException {
        Path file = Files.writeString(dir.resolve("two-lines"), "hunter2\r\nX-Injected: 1\n");

        ProxyConfigurationException fromEnvironment = assertThrows(ProxyConfigurationException.class,
                () -> load(variable -> variable.endsWith("_FILE") ? null : "hunter2\nX-Injected: 1",
                        new HeaderReference("X-One", "V", null)));
        ProxyConfigurationException fromFile = assertThrows(ProxyConfigurationException.class,
                () -> load(NO_ENVIRONMENT, new HeaderReference("X-One", null, file.toString())));

        assertFalse(fromEnvironment.getMessage().contains("hunter2"), fromEnvironment.getMessage());
        assertFalse(fromFile.getMessage().contains("hunter2"), fromFile.getMessage());
    }

    @Test
    void refusesMissingValuesRelativeFilesAndAmbiguousReferences() {
        for (HeaderReference reference : List.of(
                new HeaderReference("X-One", "UNSET", null),
                new HeaderReference("X-One", null, "relative/secret"),
                new HeaderReference("X-One", null, "/does/not/exist"),
                new HeaderReference("X-One", null, null),
                new HeaderReference("X-One", "UNSET", "/does/not/exist"))) {
            assertThrows(ProxyConfigurationException.class, () -> load(NO_ENVIRONMENT, reference),
                    reference.toString());
        }
    }

    @Test
    void redactsValuesEchoedByTheNetwork() {
        ProxyCredentials credentials = load(variable -> variable.equals("V") ? "s3cret-value" : null,
                new HeaderReference("X-One", "V", null));

        assertEquals("you sent ****", credentials.redact("you sent s3cret-value"));
    }

    @Test
    void anUnconfiguredProxyAddsNothingAndCannotRetry() {
        ProxyCredentials credentials = ProxyCredentials.none();

        assertTrue(credentials.isEmpty());
        assertTrue(credentials.headers().isEmpty());
        assertFalse(credentials.expire(Map.of()));
    }

    private static ProxyCredentials load(UnaryOperator<String> environment, HeaderReference... references) {
        return ProxyCredentials.load(List.of(references), null, environment);
    }
}
