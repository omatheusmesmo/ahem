package dev.omatheusmesmo.ahem.cli;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;

import dev.omatheusmesmo.ahem.cli.StoredProxy.StoredHeader;
import dev.omatheusmesmo.ahem.cli.StoredProxy.StoredTokenCommand;
import io.hyperfoil.tools.jjq.mapper.JqMapper;
import io.quarkus.test.junit.main.LaunchResult;
import io.quarkus.test.junit.main.QuarkusMainLauncher;
import io.quarkus.test.junit.main.QuarkusMainTest;

@QuarkusMainTest
class ProxyCommandsTest {

    private static final Path CONFIG = Path.of("target/cli-test/config.json");
    private static final JqMapper MAPPER = JqMapper.create();
    private static final String CLIENT_ID = "proxy-client-id-value";
    private static final String CLIENT_SECRET = "proxy-client-secret-value";
    private static final String INFO_BODY = "{\"name\":\"ahem\",\"version\":\"1.2.3\",\"buildTime\":\"2026-12-19T10:00:00Z\",\"commit\":\"abc1234\",\"sourceUrl\":\"https://github.com/omatheusmesmo/ahem\"}";
    private static final String SIGN_IN = "https://team.example.com/cdn-cgi/access/login/app?meta=sign-in-jwt";

    private static WireMockServer wiremock;
    private static String server;

    record ErrorOutput(boolean error, int status, String title, String detail) {
    }

    @BeforeAll
    static void startServer() {
        wiremock = new WireMockServer(WireMockConfiguration.options().dynamicPort());
        wiremock.start();
        server = "http://localhost:" + wiremock.port();
    }

    @AfterAll
    static void stopServer() {
        wiremock.stop();
    }

    @BeforeEach
    void reset() throws IOException {
        wiremock.resetMappings();
        wiremock.resetRequests();
        Files.deleteIfExists(CONFIG);
        Files.createDirectories(CONFIG.getParent());
        wiremock.stubFor(get(urlPathEqualTo("/api/v1/info")).atPriority(9)
                .willReturn(aResponse().withStatus(302).withHeader("Location", SIGN_IN)));
    }

    @AfterEach
    void forget() throws IOException {
        Files.deleteIfExists(CONFIG);
    }

    @Test
    void sendsTheHeadersReadFromTheFilesTheConfigurationNames(QuarkusMainLauncher launcher, @TempDir Path dir)
            throws IOException {
        configureHeaders(dir);
        requireHeaders();

        LaunchResult result = launcher.launch("info", "--server", server, "--api-key", "ahm_test");

        assertEquals(0, result.exitCode(), result::getErrorOutput);
        wiremock.verify(1, getRequestedFor(urlPathEqualTo("/api/v1/info"))
                .withHeader("Authorization", equalTo("Bearer ahm_test"))
                .withHeader("CF-Access-Client-Id", equalTo(CLIENT_ID))
                .withHeader("CF-Access-Client-Secret", equalTo(CLIENT_SECRET)));
    }

    @Test
    void withoutTheHeadersSaysThatAProxyWantsACredentialAndDoesNotFollowTheRedirect(QuarkusMainLauncher launcher) {
        requireHeaders();

        LaunchResult result = launcher.launch("info", "--server", server, "--api-key", "ahm_test");

        assertEquals(3, result.exitCode(), result::getErrorOutput);
        ErrorOutput error = MAPPER.fromJson(result.getErrorOutput(), ErrorOutput.class);
        assertEquals(302, error.status());
        assertTrue(error.detail().contains("sign-in page at https://team.example.com"), error::detail);
        assertTrue(error.detail().contains("proxy headers"), error::detail);
        assertFalse(result.getErrorOutput().contains("sign-in-jwt"), result::getErrorOutput);
        wiremock.verify(1, getRequestedFor(urlPathEqualTo("/api/v1/info")));
    }

    @Test
    void anHtmlPageWhereJsonWasExpectedIsNotPrinted(QuarkusMainLauncher launcher) {
        wiremock.stubFor(get(urlPathEqualTo("/api/v1/info")).atPriority(1)
                .willReturn(aResponse().withHeader("Content-Type", "text/html")
                        .withBody("<html><body>page-body-marker</body></html>")));

        LaunchResult result = launcher.launch("info", "--server", server, "--api-key", "ahm_test");

        assertEquals(3, result.exitCode(), result::getErrorOutput);
        assertTrue(result.getErrorOutput().contains("sign-in page"), result::getErrorOutput);
        assertFalse(result.getErrorOutput().contains("page-body-marker"), result::getErrorOutput);
    }

    @Test
    void verboseNamesTheHeadersAndNeverPrintsTheirValues(QuarkusMainLauncher launcher, @TempDir Path dir)
            throws IOException {
        configureHeaders(dir);
        requireHeaders();

        LaunchResult result = launcher.launch("info", "--verbose", "--server", server, "--api-key", "ahm_test");

        assertEquals(0, result.exitCode(), result::getErrorOutput);
        assertTrue(result.getErrorOutput().contains("CF-Access-Client-Secret: ****"), result::getErrorOutput);
        for (String secret : List.of(CLIENT_ID, CLIENT_SECRET, "ahm_test")) {
            assertFalse(result.getOutput().contains(secret), result::getOutput);
            assertFalse(result.getErrorOutput().contains(secret), result::getErrorOutput);
        }
    }

    @Test
    void runsTheTokenCommandAgainWhenTheProxyRefusesTheToken(QuarkusMainLauncher launcher, @TempDir Path dir)
            throws IOException {
        Path script = Files.writeString(dir.resolve("token.sh"), """
                n=$(cat "$1" 2>/dev/null || echo 0)
                n=$((n + 1))
                echo "$n" > "$1"
                echo "proxy-token-$n"
                """);
        write(new StoredProxy(null, new StoredTokenCommand("cf-access-token",
                List.of("/bin/sh", script.toString(), dir.resolve("runs").toString()), null)));
        wiremock.stubFor(get(urlPathEqualTo("/api/v1/info")).atPriority(1)
                .withHeader("cf-access-token", equalTo("proxy-token-2"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody(INFO_BODY)));

        LaunchResult result = launcher.launch("info", "--verbose", "--server", server, "--api-key", "ahm_test");

        assertEquals(0, result.exitCode(), result::getErrorOutput);
        assertFalse(result.getOutput().contains("proxy-token-"), result::getOutput);
        assertFalse(result.getErrorOutput().contains("proxy-token-"), result::getErrorOutput);
        wiremock.verify(2, getRequestedFor(urlPathEqualTo("/api/v1/info")));
    }

    @Test
    void aConfigurationFileThatCannotBeReadIsReportedBeforeAnyRequest(QuarkusMainLauncher launcher)
            throws IOException {
        for (String broken : List.of("{\"proxy\":", "{\"server\":\"x\"", "not json", "null", "[1]")) {
            Files.writeString(CONFIG, broken);

            LaunchResult result = launcher.launch("info", "--server", server, "--api-key", "ahm_test");

            assertEquals(1, result.exitCode(), () -> broken + " " + result.getErrorOutput());
            assertTrue(result.getErrorOutput().contains("Cannot read the configuration file"), result::getErrorOutput);
            assertTrue(result.getErrorOutput().contains("fix it or remove it"), result::getErrorOutput);
        }
        wiremock.verify(0, getRequestedFor(urlPathEqualTo("/api/v1/info")));
    }

    @Test
    void aConfigurationFileThatCannotBeReadIsNotReplaced(QuarkusMainLauncher launcher) throws IOException {
        String truncated = "{\"apiKey\":\"ahm_kept\"";
        Files.writeString(CONFIG, truncated);

        LaunchResult result = launcher.launch("config", "set", "server", server);

        assertEquals(1, result.exitCode(), result::getErrorOutput);
        assertEquals(truncated, Files.readString(CONFIG));
    }

    @Test
    void anInvalidProxySectionIsAUsageErrorBeforeAnyRequest(QuarkusMainLauncher launcher) throws IOException {
        write(new StoredProxy(null, new StoredTokenCommand(null, List.of("/bin/echo", "token"), null)));

        LaunchResult result = launcher.launch("info", "--server", server, "--api-key", "ahm_test");

        assertEquals(2, result.exitCode(), result::getErrorOutput);
        assertTrue(result.getErrorOutput().contains("needs the header to send the token in"), result::getErrorOutput);
        wiremock.verify(0, getRequestedFor(urlPathEqualTo("/api/v1/info")));
    }

    @Test
    void aQuotedBooleanDoesNotInventATokenCommand(QuarkusMainLauncher launcher) throws IOException {
        Files.writeString(CONFIG, "{\"pretty\":\"true\"}");
        wiremock.stubFor(get(urlPathEqualTo("/api/v1/info")).atPriority(1)
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody(INFO_BODY)));

        LaunchResult result = launcher.launch("info", "--server", server, "--api-key", "ahm_test");

        assertEquals(0, result.exitCode(), result::getErrorOutput);
    }

    @Test
    void configShowNamesTheProxyHeaders(QuarkusMainLauncher launcher, @TempDir Path dir) throws IOException {
        configureHeaders(dir);

        LaunchResult result = launcher.launch("config", "show");

        assertEquals(0, result.exitCode(), result::getErrorOutput);
        assertTrue(result.getOutput().contains("CF-Access-Client-Id"), result::getOutput);
        assertFalse(result.getOutput().contains(CLIENT_SECRET), result::getOutput);
    }

    private static void requireHeaders() {
        wiremock.stubFor(get(urlPathEqualTo("/api/v1/info")).atPriority(1)
                .withHeader("CF-Access-Client-Id", equalTo(CLIENT_ID))
                .withHeader("CF-Access-Client-Secret", equalTo(CLIENT_SECRET))
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody(INFO_BODY)));
    }

    private static void configureHeaders(Path dir) throws IOException {
        Path id = Files.writeString(dir.resolve("client-id"), CLIENT_ID + "\n");
        Path secret = Files.writeString(dir.resolve("client-secret"), CLIENT_SECRET + "\n");
        write(new StoredProxy(List.of(
                new StoredHeader("CF-Access-Client-Id", null, id.toString()),
                new StoredHeader("CF-Access-Client-Secret", null, secret.toString())), null));
    }

    private static void write(StoredProxy proxy) throws IOException {
        Files.write(CONFIG, MAPPER.toJsonBytes(StoredSettings.empty().withProxy(proxy)));
    }
}
