package dev.omatheusmesmo.ahem.cli;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.containing;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Instant;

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
class OAuthCommandsTest {

    private static final Path CONFIG = Path.of("target/cli-test/config.json");
    private static final JqMapper MAPPER = JqMapper.create();
    private static final String INFO_BODY = "{\"name\":\"ahem\",\"version\":\"1.2.3\",\"buildTime\":\"2026-12-19T10:00:00Z\",\"commit\":\"abc1234\",\"sourceUrl\":\"https://github.com/omatheusmesmo/ahem\"}";

    private static WireMockServer wiremock;
    private static String server;

    @BeforeAll
    static void startServer() {
        wiremock = new WireMockServer(WireMockConfiguration.options().dynamicPort());
        wiremock.start();
        server = "http://127.0.0.1:" + wiremock.port();
    }

    @AfterAll
    static void stopServer() {
        wiremock.stop();
    }

    record AuthCheckResult(boolean authenticated, String server, String version, String authMode, String role,
            String expiresAt) {
    }

    record LogoutResult(boolean loggedOut, boolean revoked, String file) {
    }

    record ErrorOutput(boolean error, int status, String title, String detail) {
    }

    record LoginResult(boolean authenticated, String authMode, String role, String clientId) {
    }

    @BeforeEach
    void reset() throws IOException {
        wiremock.resetMappings();
        wiremock.resetRequests();
        Files.deleteIfExists(CONFIG);
        Files.createDirectories(CONFIG.getParent());
        stubDiscovery();
    }

    @Test
    void refreshesExpiringTokenAtomicallyAndPreservesGlobalSettings(QuarkusMainLauncher launcher) throws IOException {
        String soonExpiring = Instant.now().plusSeconds(30).toString();
        StoredSettings initial = StoredSettings.empty()
                .withServer(server)
                .withOutput("json")
                .withPretty(Boolean.FALSE)
                .withDefaultSeries("my-series")
                .withOAuth("aht_old", "ahr_old", soonExpiring, "ahc_cli", "editor");
        Files.write(CONFIG, MAPPER.toJsonBytes(initial));

        wiremock.stubFor(post(urlPathEqualTo("/oauth/token"))
                .withRequestBody(containing("refresh_token=ahr_old"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody(
                        """
                                {"access_token":"aht_new","refresh_token":"ahr_new","token_type":"Bearer","expires_in":900,"scope":"editor"}
                                """)));
        wiremock.stubFor(get(urlPathEqualTo("/api/v1/info"))
                .withHeader("Authorization", equalTo("Bearer aht_new"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody(INFO_BODY)));

        LaunchResult result = launcher.launch("auth", "check");
        assertEquals(0, result.exitCode(), result::getErrorOutput);
        AuthCheckResult check = MAPPER.fromJson(result.getOutput(), AuthCheckResult.class);
        assertTrue(check.authenticated());
        assertEquals("oauth", check.authMode());
        assertEquals("editor", check.role());
        assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(CONFIG)));

        StoredSettings updated = MAPPER.fromJson(Files.readAllBytes(CONFIG), StoredSettings.class);
        assertEquals("aht_new", updated.accessToken());
        assertEquals("ahr_new", updated.refreshToken());
        assertEquals("my-series", updated.defaultSeries());
        assertEquals("json", updated.output());
    }

    @Test
    void retriesOnceOn401ByRefreshingOAuthToken(QuarkusMainLauncher launcher) throws IOException {
        String future = Instant.now().plusSeconds(600).toString();
        StoredSettings initial = StoredSettings.empty()
                .withServer(server)
                .withOAuth("aht_stale", "ahr_valid", future, "ahc_cli", "reader");
        Files.write(CONFIG, MAPPER.toJsonBytes(initial));

        wiremock.stubFor(get(urlPathEqualTo("/api/v1/info"))
                .withHeader("Authorization", equalTo("Bearer aht_stale"))
                .willReturn(aResponse().withStatus(401).withHeader("Content-Type", "application/problem+json")
                        .withBody("{\"type\":\"about:blank\",\"title\":\"Unauthorized\",\"status\":401}")));
        wiremock.stubFor(post(urlPathEqualTo("/oauth/token"))
                .withRequestBody(containing("refresh_token=ahr_valid"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody(
                        """
                                {"access_token":"aht_fresh","refresh_token":"ahr_fresh","token_type":"Bearer","expires_in":900,"scope":"reader"}
                                """)));
        wiremock.stubFor(get(urlPathEqualTo("/api/v1/info"))
                .withHeader("Authorization", equalTo("Bearer aht_fresh"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody(INFO_BODY)));

        LaunchResult result = launcher.launch("info");
        assertEquals(0, result.exitCode(), result::getErrorOutput);
        wiremock.verify(1, postRequestedFor(urlPathEqualTo("/oauth/token")));
    }

    @Test
    void failsCleanlyWithAuthExitCodeWhenRefreshTokenIsRevoked(QuarkusMainLauncher launcher) throws IOException {
        String soon = Instant.now().plusSeconds(10).toString();
        StoredSettings initial = StoredSettings.empty()
                .withServer(server)
                .withOAuth("aht_dead", "ahr_revoked", soon, "ahc_cli", "reader");
        Files.write(CONFIG, MAPPER.toJsonBytes(initial));

        wiremock.stubFor(post(urlPathEqualTo("/oauth/token"))
                .willReturn(aResponse().withStatus(400).withHeader("Content-Type", "application/json")
                        .withBody("{\"error\":\"invalid_grant\",\"error_description\":\"revoked\"}")));

        LaunchResult result = launcher.launch("info");
        assertEquals(3, result.exitCode());
        ErrorOutput error = MAPPER.fromJson(result.getErrorOutput(), ErrorOutput.class);
        assertTrue(error.detail().contains("ahem auth login"), result::getErrorOutput);
    }

    @Test
    void authLogoutRevokesRemoteTokenAndClearsLocalOAuthWhileKeepingGlobalSettings(QuarkusMainLauncher launcher)
            throws IOException {
        String future = Instant.now().plusSeconds(600).toString();
        StoredSettings initial = StoredSettings.empty()
                .withServer(server)
                .withOutput("json")
                .withDefaultSeries("keep-me")
                .withOAuth("aht_active", "ahr_active", future, "ahc_cli", "editor");
        Files.write(CONFIG, MAPPER.toJsonBytes(initial));

        wiremock.stubFor(post(urlPathEqualTo("/oauth/revoke"))
                .willReturn(aResponse().withStatus(200)));

        LaunchResult result = launcher.launch("auth", "logout");
        assertEquals(0, result.exitCode(), result::getErrorOutput);
        LogoutResult logout = MAPPER.fromJson(result.getOutput(), LogoutResult.class);
        assertTrue(logout.loggedOut());
        assertTrue(logout.revoked());

        wiremock.verify(1, postRequestedFor(urlPathEqualTo("/oauth/revoke"))
                .withRequestBody(containing("token=ahr_active")));

        StoredSettings after = MAPPER.fromJson(Files.readAllBytes(CONFIG), StoredSettings.class);
        assertNull(after.accessToken());
        assertNull(after.refreshToken());
        assertEquals("keep-me", after.defaultSeries());
        assertEquals(server, after.server());
    }

    @Test
    void authLogoutClearsTheLocalSessionWhenTheServerCannotBeReached(QuarkusMainLauncher launcher)
            throws IOException {
        String future = Instant.now().plusSeconds(600).toString();
        StoredSettings initial = StoredSettings.empty()
                .withServer("http://127.0.0.1:1")
                .withOAuth("aht_active", "ahr_active", future, "ahc_cli", "editor");
        Files.write(CONFIG, MAPPER.toJsonBytes(initial));

        LaunchResult result = launcher.launch("auth", "logout");

        assertEquals(0, result.exitCode(), result::getErrorOutput);
        LogoutResult logout = MAPPER.fromJson(result.getOutput(), LogoutResult.class);
        assertTrue(logout.loggedOut());
        assertFalse(logout.revoked());
        StoredSettings after = MAPPER.fromJson(Files.readAllBytes(CONFIG), StoredSettings.class);
        assertNull(after.accessToken());
        assertNull(after.refreshToken());
    }

    @Test
    void authLogoutWithoutAStoredSessionAsksTheServerForNothing(QuarkusMainLauncher launcher) throws IOException {
        Files.write(CONFIG, MAPPER.toJsonBytes(StoredSettings.empty().withServer(server).withOutput("json")));

        LaunchResult result = launcher.launch("auth", "logout");

        assertEquals(0, result.exitCode(), result::getErrorOutput);
        LogoutResult logout = MAPPER.fromJson(result.getOutput(), LogoutResult.class);
        assertTrue(logout.loggedOut());
        assertFalse(logout.revoked());
        wiremock.verify(0, postRequestedFor(urlPathEqualTo("/oauth/revoke")));
        assertEquals("json", MAPPER.fromJson(Files.readAllBytes(CONFIG), StoredSettings.class).output());
    }

    @Test
    void explicitApiKeyOverridesStoredOAuthToken(QuarkusMainLauncher launcher) throws IOException {
        String future = Instant.now().plusSeconds(600).toString();
        StoredSettings initial = StoredSettings.empty()
                .withServer(server)
                .withOAuth("aht_stored", "ahr_stored", future, "ahc_cli", "reader");
        Files.write(CONFIG, MAPPER.toJsonBytes(initial));

        wiremock.stubFor(get(urlPathEqualTo("/api/v1/info"))
                .withHeader("Authorization", equalTo("Bearer ahm_override"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody(INFO_BODY)));

        LaunchResult result = launcher.launch("auth", "check", "--api-key", "ahm_override");
        assertEquals(0, result.exitCode(), result::getErrorOutput);
        AuthCheckResult check = MAPPER.fromJson(result.getOutput(), AuthCheckResult.class);
        assertEquals("api-key", check.authMode());
        assertFalse(result.getOutput().contains("aht_stored"));
        wiremock.verify(1, getRequestedFor(urlPathEqualTo("/api/v1/info"))
                .withHeader("Authorization", equalTo("Bearer ahm_override")));
    }

    @Test
    void loginWarnsWhenTheServerGrantsAnotherRoleThanTheOneAskedFor(QuarkusMainLauncher launcher) throws IOException {
        Files.write(CONFIG, MAPPER.toJsonBytes(StoredSettings.empty().withServer(server)));
        stubRegistrationAndCodeExchange("reader");

        LaunchResult result = launchApproving("consent-code", launcher, "auth", "login", "--role", "approver");

        assertEquals(0, result.exitCode(), result::getErrorOutput);
        LoginResult login = MAPPER.fromJson(result.getOutput(), LoginResult.class);
        assertTrue(login.authenticated());
        assertEquals("reader", login.role());
        assertTrue(result.getErrorOutput().contains("you asked for approver and the server granted reader"),
                result::getErrorOutput);
        assertTrue(result.getErrorOutput().contains("ahem auth login --role=approver"), result::getErrorOutput);
        StoredSettings stored = MAPPER.fromJson(Files.readAllBytes(CONFIG), StoredSettings.class);
        assertEquals("reader", stored.role());
        assertEquals("aht_login", stored.accessToken());
        wiremock.verify(1, postRequestedFor(urlPathEqualTo("/oauth/token"))
                .withRequestBody(containing("grant_type=authorization_code"))
                .withRequestBody(containing("code=consent-code")));
    }

    @Test
    void loginSaysNothingAboutTheRoleWhenTheServerGrantsTheOneAskedFor(QuarkusMainLauncher launcher)
            throws IOException {
        Files.write(CONFIG, MAPPER.toJsonBytes(StoredSettings.empty().withServer(server)));
        stubRegistrationAndCodeExchange("approver");

        LaunchResult result = launchApproving("consent-code", launcher, "auth", "login", "--role", "approver");

        assertEquals(0, result.exitCode(), result::getErrorOutput);
        assertEquals("approver", MAPPER.fromJson(result.getOutput(), LoginResult.class).role());
        assertFalse(result.getErrorOutput().contains("Warning"), result::getErrorOutput);
    }

    /** Runs a command while the test browser answers the consent page with this authorization code. */
    private static LaunchResult launchApproving(String code, QuarkusMainLauncher launcher, String... arguments) {
        System.setProperty(RecordingBrowserLauncher.APPROVE_WITH_CODE, code);
        try {
            return launcher.launch(arguments);
        } finally {
            System.clearProperty(RecordingBrowserLauncher.APPROVE_WITH_CODE);
        }
    }

    private static void stubRegistrationAndCodeExchange(String grantedRole) {
        wiremock.stubFor(post(urlPathEqualTo("/oauth/register"))
                .willReturn(aResponse().withStatus(201).withHeader("Content-Type", "application/json")
                        .withBody("{\"client_id\":\"ahc_login\",\"client_name\":\"ahem-cli\"}")));
        wiremock.stubFor(post(urlPathEqualTo("/oauth/token"))
                .withRequestBody(containing("grant_type=authorization_code"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody(
                        """
                                {"access_token":"aht_login","refresh_token":"ahr_login","token_type":"Bearer","expires_in":900,"scope":"%s"}
                                """
                                .formatted(grantedRole))));
    }

    private static void stubDiscovery() {
        wiremock.stubFor(get(urlPathEqualTo("/.well-known/oauth-authorization-server"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody("""
                        {
                          "issuer": "%s",
                          "authorization_endpoint": "%s/oauth/authorize",
                          "token_endpoint": "%s/oauth/token",
                          "registration_endpoint": "%s/oauth/register",
                          "revocation_endpoint": "%s/oauth/revoke"
                        }
                        """.formatted(server, server, server, server, server))));
    }
}
