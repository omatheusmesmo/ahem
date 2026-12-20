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
import java.nio.file.attribute.PosixFilePermissions;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;

import io.hyperfoil.tools.jjq.mapper.JqMapper;
import io.quarkus.test.junit.main.LaunchResult;
import io.quarkus.test.junit.main.QuarkusMainLauncher;
import io.quarkus.test.junit.main.QuarkusMainTest;

@QuarkusMainTest
class AhemCliTest {

    private static final Path CONFIG = Path.of("target/cli-test/config.json");
    private static final JqMapper MAPPER = JqMapper.create();
    private static final String INFO_BODY = "{\"name\":\"ahem\",\"version\":\"1.2.3\",\"buildTime\":\"2026-12-19T10:00:00Z\",\"commit\":\"abc1234\",\"sourceUrl\":\"https://github.com/omatheusmesmo/ahem\"}";

    private static WireMockServer wiremock;
    private static String server;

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

    record Version(String name, String version, String commit, String sourceUrl, String license) {
    }

    record ServerInfo(String name, String version, String buildTime, String commit, String sourceUrl) {
    }

    record ErrorOutput(boolean error, int status, String title, String detail) {
    }

    record AuthCheck(boolean authenticated, String server, String version) {
    }

    record Cleared(boolean cleared) {
    }

    private static <T> T read(String text, Class<T> type) {
        return MAPPER.fromJson(text, type);
    }

    @BeforeEach
    void clean() throws IOException {
        wiremock.resetMappings();
        wiremock.resetRequests();
        Files.deleteIfExists(CONFIG);
    }

    @Test
    void versionPrintsCleanJsonOnStandardOutput(QuarkusMainLauncher launcher) {
        LaunchResult result = launcher.launch("version");

        assertEquals(0, result.exitCode());
        Version json = read(result.getOutput(), Version.class);
        assertTrue(json.version().matches("\\d+\\.\\d+\\.\\d+(-SNAPSHOT)?"), result::getOutput);
        assertEquals("", result.getErrorOutput());
    }

    @Test
    void versionVerbosePrintsCommitSourceUrlAndLicense(QuarkusMainLauncher launcher) {
        LaunchResult result = launcher.launch("version", "--verbose");

        assertEquals(0, result.exitCode(), result::getErrorOutput);
        Version json = read(result.getOutput(), Version.class);
        assertTrue(json.version().matches("\\d+\\.\\d+\\.\\d+(-SNAPSHOT)?"), result::getOutput);
        assertFalse(json.commit() == null || json.commit().isBlank(), result::getOutput);
        assertEquals("https://github.com/omatheusmesmo/ahem", json.sourceUrl());
        assertEquals("AGPL-3.0-only", json.license());
        assertEquals("", result.getErrorOutput());
    }

    @Test
    void versionVerboseAsTablePrintsSourceUrlAndLicense(QuarkusMainLauncher launcher) {
        LaunchResult result = launcher.launch("version", "--verbose", "--output", "table");

        assertEquals(0, result.exitCode(), result::getErrorOutput);
        assertTrue(result.getOutput().contains("sourceUrl"), result::getOutput);
        assertTrue(result.getOutput().contains("https://github.com/omatheusmesmo/ahem"), result::getOutput);
        assertTrue(result.getOutput().contains("AGPL-3.0-only"), result::getOutput);
    }

    @Test
    void versionAsTableHasNoJsonAndNoEscapeCodes(QuarkusMainLauncher launcher) {
        LaunchResult result = launcher.launch("version", "--output", "table");

        assertEquals(0, result.exitCode());
        assertTrue(result.getOutput().startsWith("name"), result::getOutput);
        assertFalse(result.getOutput().contains("\u001b"), result::getOutput);
    }

    @Test
    void infoSendsTheBearerTokenAndPrintsTheServerResponse(QuarkusMainLauncher launcher) {
        wiremock.stubFor(get(urlPathEqualTo("/api/v1/info")).withHeader("Authorization", equalTo("Bearer ahm_secret"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody(INFO_BODY)));

        LaunchResult result = launcher.launch("info", "--server", server, "--api-key", "ahm_secret");

        assertEquals(0, result.exitCode(), result::getErrorOutput);
        ServerInfo json = read(result.getOutput(), ServerInfo.class);
        assertEquals("ahem", json.name());
        assertEquals("1.2.3", json.version());
        assertEquals("abc1234", json.commit());
        assertEquals("https://github.com/omatheusmesmo/ahem", json.sourceUrl());
        assertEquals("", result.getErrorOutput());
    }

    @Test
    void rejectedKeyExitsWithAuthenticationCodeAndProblemOnStandardError(QuarkusMainLauncher launcher) {
        wiremock.stubFor(get(urlPathEqualTo("/api/v1/info")).willReturn(aResponse().withStatus(401)
                .withHeader("Content-Type", "application/problem+json").withBody(
                        "{\"type\":\"about:blank\",\"title\":\"Unauthorized\",\"status\":401,\"detail\":\"Bad key\",\"instance\":\"/api/v1/info\"}")));

        LaunchResult result = launcher.launch("info", "--server", server, "--api-key", "ahm_wrong");

        assertEquals(3, result.exitCode());
        assertEquals("", result.getOutput());
        ErrorOutput error = read(result.getErrorOutput(), ErrorOutput.class);
        assertTrue(error.error());
        assertEquals(401, error.status());
        assertEquals("Unauthorized", error.title());
        assertEquals("Bad key", error.detail());
    }

    @Test
    void serverProblemExitsWithFailureCode(QuarkusMainLauncher launcher) {
        wiremock.stubFor(get(urlPathEqualTo("/api/v1/info")).willReturn(aResponse().withStatus(500)
                .withHeader("Content-Type", "application/problem+json").withBody(
                        "{\"type\":\"about:blank\",\"title\":\"Internal Server Error\",\"status\":500,\"instance\":\"/api/v1/info\"}")));

        LaunchResult result = launcher.launch("info", "--server", server, "--api-key", "ahm_key");

        assertEquals(1, result.exitCode());
        ErrorOutput error = read(result.getErrorOutput(), ErrorOutput.class);
        assertEquals(500, error.status());
        assertEquals("Internal Server Error", error.title());
    }

    @Test
    void connectionRefusedExitsWithUnreachableCode(QuarkusMainLauncher launcher) {
        LaunchResult result = launcher.launch("info", "--server", "http://127.0.0.1:1");

        assertEquals(4, result.exitCode());
        assertEquals("", result.getOutput());
        assertEquals("Server unreachable", read(result.getErrorOutput(), ErrorOutput.class).title());
    }

    @Test
    void unknownOptionIsAUsageErrorWithNothingOnStandardOutput(QuarkusMainLauncher launcher) {
        LaunchResult result = launcher.launch("version", "--bogus");

        assertEquals(2, result.exitCode());
        assertEquals("", result.getOutput());
        assertFalse(result.getErrorOutput().isBlank());
    }

    @Test
    void invalidOutputFormatIsAUsageError(QuarkusMainLauncher launcher) {
        LaunchResult result = launcher.launch("version", "--output", "xml");

        assertEquals(2, result.exitCode());
        assertEquals("Usage error", read(result.getErrorOutput(), ErrorOutput.class).title());
    }

    @Test
    void authSetStoresTheKeyWithOwnerOnlyPermissionsAndLaterCallsUseIt(QuarkusMainLauncher launcher)
            throws IOException {
        wiremock.stubFor(get(urlPathEqualTo("/api/v1/info")).withHeader("Authorization", equalTo("Bearer ahm_stored"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody(INFO_BODY)));

        LaunchResult set = launcher.launch("auth", "set", "--server", server, "ahm_stored");
        LaunchResult check = launcher.launch("auth", "check");

        assertEquals(0, set.exitCode(), set::getErrorOutput);
        assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(CONFIG)));
        assertFalse(set.getOutput().contains("ahm_stored"));
        assertEquals(0, check.exitCode(), check::getErrorOutput);
        assertTrue(read(check.getOutput(), AuthCheck.class).authenticated());
        wiremock.verify(1, getRequestedFor(urlPathEqualTo("/api/v1/info")));
    }

    @Test
    void authClearRemovesTheConfigurationFile(QuarkusMainLauncher launcher) {
        launcher.launch("auth", "set", "--server", server, "ahm_stored");

        LaunchResult clear = launcher.launch("auth", "clear");

        assertEquals(0, clear.exitCode(), clear::getErrorOutput);
        assertTrue(read(clear.getOutput(), Cleared.class).cleared());
        assertFalse(Files.exists(CONFIG));
    }

    @Test
    void completionPrintsAScriptForBash(QuarkusMainLauncher launcher) {
        LaunchResult result = launcher.launch("completion", "bash");

        assertEquals(0, result.exitCode(), result::getErrorOutput);
        assertTrue(result.getOutput().contains("ahem"), result::getOutput);
    }

    @Test
    void completionPrintsAScriptForZsh(QuarkusMainLauncher launcher) {
        LaunchResult result = launcher.launch("completion", "zsh");

        assertEquals(0, result.exitCode(), result::getErrorOutput);
        assertTrue(result.getOutput().contains("ahem"), result::getOutput);
    }

    @Test
    void prettyFlagIndentsJsonOutput(QuarkusMainLauncher launcher) {
        LaunchResult result = launcher.launch("version", "--pretty");

        assertEquals(0, result.exitCode(), result::getErrorOutput);
        assertTrue(result.getOutput().contains("\n  "), result::getOutput);
        assertTrue(read(result.getOutput(), Version.class).version().matches("\\d+\\.\\d+\\.\\d+(-SNAPSHOT)?"),
                result::getOutput);
    }

    @Test
    void apiKeyFlagOverridesStoredKey(QuarkusMainLauncher launcher) {
        wiremock.stubFor(get(urlPathEqualTo("/api/v1/info")).withHeader("Authorization", equalTo("Bearer ahm_override"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody(INFO_BODY)));

        launcher.launch("auth", "set", "--server", server, "ahm_stored");
        LaunchResult result = launcher.launch("info", "--api-key", "ahm_override");

        assertEquals(0, result.exitCode(), result::getErrorOutput);
        assertEquals("ahem", read(result.getOutput(), Version.class).name());
        wiremock.verify(1, getRequestedFor(urlPathEqualTo("/api/v1/info"))
                .withHeader("Authorization", equalTo("Bearer ahm_override")));
    }
}
