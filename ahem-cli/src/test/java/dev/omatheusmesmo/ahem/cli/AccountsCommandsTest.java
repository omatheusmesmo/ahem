package dev.omatheusmesmo.ahem.cli;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.delete;
import static com.github.tomakehurst.wiremock.client.WireMock.deleteRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import com.github.tomakehurst.wiremock.stubbing.Scenario;

import io.hyperfoil.tools.jjq.mapper.JqMapper;
import io.quarkus.test.junit.main.LaunchResult;
import io.quarkus.test.junit.main.QuarkusMainLauncher;
import io.quarkus.test.junit.main.QuarkusMainTest;

@QuarkusMainTest
class AccountsCommandsTest {

    private static final JqMapper MAPPER = JqMapper.create();
    private static final String ACCOUNT_ID = "11111111-1111-1111-1111-111111111111";

    private static WireMockServer wiremock;
    private static String server;

    record Account(String id, String network, String externalId, String handle, String displayName, String status,
            String createdAt, String updatedAt) {
    }

    record ConnectOutput(String id, String network, String handle, boolean connected, String authorizationUrl) {
    }

    record Health(String accountId, String network, String handle, String status, String healthStatus,
            int publishingQuotaUsed, int publishingQuotaLimit) {
    }

    record Removed(String removed, boolean ok) {
    }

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
    void clean() {
        wiremock.resetMappings();
        wiremock.resetRequests();
    }

    private static String accountJson(String id, String network, String handle) {
        return "{\"id\":\"" + id + "\",\"network\":\"" + network + "\",\"externalId\":\"ext-1\","
                + "\"handle\":\"" + handle + "\",\"displayName\":\"Owner\",\"status\":\"ACTIVE\","
                + "\"createdAt\":\"2026-12-20T10:00:00Z\",\"updatedAt\":\"2026-12-20T10:00:00Z\"}";
    }

    @Test
    void listAndGetAccounts(QuarkusMainLauncher launcher) {
        wiremock.stubFor(get(urlPathEqualTo("/api/v1/accounts"))
                .withQueryParam("page", equalTo("0"))
                .withQueryParam("size", equalTo("20"))
                .withHeader("Authorization", equalTo("Bearer ahm_test"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json")
                        .withBody("[" + accountJson(ACCOUNT_ID, "linkedin", "owner") + "]")));
        wiremock.stubFor(get(urlPathEqualTo("/api/v1/accounts/" + ACCOUNT_ID))
                .withHeader("Authorization", equalTo("Bearer ahm_test"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json")
                        .withBody(accountJson(ACCOUNT_ID, "linkedin", "owner"))));

        LaunchResult list = launcher.launch("accounts", "list", "--server", server, "--api-key", "ahm_test");
        LaunchResult get = launcher.launch("accounts", "get", "--server", server, "--api-key", "ahm_test", ACCOUNT_ID);

        assertEquals(0, list.exitCode(), list::getErrorOutput);
        Account[] rows = MAPPER.fromJson(list.getOutput(), Account[].class);
        assertEquals(1, rows.length);
        assertEquals("linkedin", rows[0].network());
        assertEquals(0, get.exitCode(), get::getErrorOutput);
        Account account = MAPPER.fromJson(get.getOutput(), Account.class);
        assertEquals(ACCOUNT_ID, account.id());
        assertEquals("owner", account.handle());
    }

    @Test
    void connectTokenReadsTheTokenFromAFileAndNeverPrintsIt(QuarkusMainLauncher launcher) throws IOException {
        Path file = Files.createTempFile("ahem-token", ".txt");
        Files.writeString(file, "made-up-pasted-token\n");
        wiremock.stubFor(post(urlPathEqualTo("/api/v1/accounts/connect/instagram/token"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json")
                        .withBody(accountJson(ACCOUNT_ID, "instagram", "@owner"))));
        try {
            LaunchResult result = launcher.launch("accounts", "connect-token", "--server", server, "--api-key",
                    "ahm_test", "--totp", "123456", "--token-file", file.toString(), "instagram");

            assertEquals(0, result.exitCode(), result::getErrorOutput);
            wiremock.verify(1, postRequestedFor(urlPathEqualTo("/api/v1/accounts/connect/instagram/token"))
                    .withHeader("X-Ahem-Totp", equalTo("123456"))
                    .withRequestBody(equalToJson("{\"token\":\"made-up-pasted-token\"}")));
            assertFalse(result.getOutput().contains("made-up-pasted-token"), result::getOutput);
            assertFalse(result.getErrorOutput().contains("made-up-pasted-token"), result::getErrorOutput);
        } finally {
            Files.delete(file);
        }
    }

    @Test
    void connectTokenWithoutAReadableFileSendsNothing(QuarkusMainLauncher launcher) {
        LaunchResult result = launcher.launch("accounts", "connect-token", "--server", server, "--api-key",
                "ahm_test", "--token-file", "/nonexistent/ahem-token", "instagram");

        assertEquals(2, result.exitCode(), result::getErrorOutput);
        wiremock.verify(0, postRequestedFor(urlPathEqualTo("/api/v1/accounts/connect/instagram/token")));
    }

    @Test
    void listFailureExitsWithOne(QuarkusMainLauncher launcher) {
        wiremock.stubFor(get(urlPathEqualTo("/api/v1/accounts")).willReturn(aResponse().withStatus(500)
                .withHeader("Content-Type", "application/problem+json")
                .withBody("{\"type\":\"about:blank\",\"title\":\"Internal Server Error\",\"status\":500,"
                        + "\"detail\":\"Boom\",\"instance\":\"/api/v1/accounts\"}")));

        LaunchResult result = launcher.launch("accounts", "list", "--server", server, "--api-key", "ahm_test");

        assertEquals(1, result.exitCode());
        assertEquals(500, MAPPER.fromJson(result.getErrorOutput(), ErrorOutput.class).status());
    }

    @Test
    void getFailureExitsWithOne(QuarkusMainLauncher launcher) {
        wiremock.stubFor(get(urlPathEqualTo("/api/v1/accounts/" + ACCOUNT_ID)).willReturn(aResponse().withStatus(404)
                .withHeader("Content-Type", "application/problem+json")
                .withBody("{\"type\":\"about:blank\",\"title\":\"Not Found\",\"status\":404,"
                        + "\"detail\":\"Missing\",\"instance\":\"/api/v1/accounts/" + ACCOUNT_ID + "\"}")));

        LaunchResult result = launcher.launch("accounts", "get", "--server", server, "--api-key", "ahm_test",
                ACCOUNT_ID);

        assertEquals(1, result.exitCode());
        assertEquals(404, MAPPER.fromJson(result.getErrorOutput(), ErrorOutput.class).status());
    }

    @Test
    void connectPrintsUrlOnStderrAndPollsUntilAccountAppears(QuarkusMainLauncher launcher) {
        wiremock.stubFor(get(urlPathEqualTo("/api/v1/accounts")).inScenario("connect")
                .whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody("[]"))
                .willSetStateTo("connected"));
        wiremock.stubFor(get(urlPathEqualTo("/api/v1/accounts")).inScenario("connect")
                .whenScenarioStateIs("connected")
                .willReturn(aResponse().withHeader("Content-Type", "application/json")
                        .withBody("[" + accountJson(ACCOUNT_ID, "linkedin", "owner") + "]")));
        wiremock.stubFor(post(urlPathEqualTo("/api/v1/accounts/connect/linkedin"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json")
                        .withBody("{\"authorizationUrl\":\"https://auth.example/start\","
                                + "\"expiresAt\":\"2026-12-20T10:05:00Z\"}")));

        LaunchResult result = launcher.launch("accounts", "connect", "--server", server, "--api-key", "ahm_test",
                "--timeout", "3", "linkedin");

        assertEquals(0, result.exitCode(), result::getErrorOutput);
        ConnectOutput output = MAPPER.fromJson(result.getOutput(), ConnectOutput.class);
        assertTrue(output.connected());
        assertEquals(ACCOUNT_ID, output.id());
        assertTrue(result.getErrorOutput().contains("https://auth.example/start"), result::getErrorOutput);
        assertTrue(result.getErrorOutput().contains(RecordingBrowserLauncher.PREFIX + "https://auth.example/start"),
                result::getErrorOutput);
        wiremock.verify(1, postRequestedFor(urlPathEqualTo("/api/v1/accounts/connect/linkedin")));
    }

    @Test
    void connectTimesOutCleanlyAndReportsFailure(QuarkusMainLauncher launcher) {
        wiremock.stubFor(get(urlPathEqualTo("/api/v1/accounts"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody("[]")));
        wiremock.stubFor(post(urlPathEqualTo("/api/v1/accounts/connect/linkedin"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json")
                        .withBody("{\"authorizationUrl\":\"https://auth.example/wait\","
                                + "\"expiresAt\":\"2026-12-20T10:05:00Z\"}")));

        LaunchResult timedOut = launcher.launch("accounts", "connect", "--server", server, "--api-key", "ahm_test",
                "--timeout", "1", "linkedin");

        assertEquals(0, timedOut.exitCode(), timedOut::getErrorOutput);
        ConnectOutput output = MAPPER.fromJson(timedOut.getOutput(), ConnectOutput.class);
        assertFalse(output.connected());
        assertEquals("https://auth.example/wait", output.authorizationUrl());

        wiremock.resetMappings();
        wiremock.stubFor(get(urlPathEqualTo("/api/v1/accounts"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody("[]")));
        wiremock.stubFor(post(urlPathEqualTo("/api/v1/accounts/connect/x"))
                .willReturn(aResponse().withStatus(400).withHeader("Content-Type", "application/problem+json")
                        .withBody("{\"type\":\"about:blank\",\"title\":\"Not configured\",\"status\":400,"
                                + "\"detail\":\"Missing credentials\",\"instance\":\"/api/v1/accounts/connect/x\"}")));

        LaunchResult failed = launcher.launch("accounts", "connect", "--server", server, "--api-key", "ahm_test", "x");
        assertEquals(1, failed.exitCode());
        assertEquals(400, MAPPER.fromJson(failed.getErrorOutput(), ErrorOutput.class).status());
    }

    @Test
    void healthAndRemoveWorkAndHandleErrors(QuarkusMainLauncher launcher) {
        String healthBody = "[{\"accountId\":\"" + ACCOUNT_ID + "\",\"network\":\"linkedin\",\"handle\":\"owner\","
                + "\"status\":\"ACTIVE\",\"healthStatus\":\"HEALTHY\",\"accessTokenExpiresAt\":null,"
                + "\"refreshTokenExpiresAt\":null,\"reauthRequiredBy\":null,\"publishingQuotaUsed\":1,"
                + "\"publishingQuotaLimit\":10,\"permissionHint\":null}]";
        wiremock.stubFor(get(urlPathEqualTo("/api/v1/accounts/health"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody(healthBody)));
        wiremock.stubFor(delete(urlPathEqualTo("/api/v1/accounts/" + ACCOUNT_ID))
                .willReturn(aResponse().withStatus(204)));

        LaunchResult health = launcher.launch("accounts", "health", "--server", server, "--api-key", "ahm_test");
        LaunchResult remove = launcher.launch("accounts", "remove", "--server", server, "--api-key", "ahm_test",
                ACCOUNT_ID);

        assertEquals(0, health.exitCode(), health::getErrorOutput);
        Health[] rows = MAPPER.fromJson(health.getOutput(), Health[].class);
        assertEquals(1, rows.length);
        assertEquals("HEALTHY", rows[0].healthStatus());
        assertEquals(0, remove.exitCode(), remove::getErrorOutput);
        assertTrue(MAPPER.fromJson(remove.getOutput(), Removed.class).ok());
        wiremock.verify(1, getRequestedFor(urlPathEqualTo("/api/v1/accounts/health")));
        wiremock.verify(1, deleteRequestedFor(urlPathEqualTo("/api/v1/accounts/" + ACCOUNT_ID)));

        wiremock.stubFor(get(urlPathEqualTo("/api/v1/accounts/health")).willReturn(aResponse().withStatus(500)
                .withHeader("Content-Type", "application/problem+json")
                .withBody("{\"type\":\"about:blank\",\"title\":\"Server Error\",\"status\":500,"
                        + "\"detail\":\"Fail\",\"instance\":\"/api/v1/accounts/health\"}")));
        wiremock.stubFor(delete(urlPathEqualTo("/api/v1/accounts/" + ACCOUNT_ID))
                .willReturn(aResponse().withStatus(404).withHeader("Content-Type", "application/problem+json")
                        .withBody("{\"type\":\"about:blank\",\"title\":\"Not Found\",\"status\":404,"
                                + "\"detail\":\"Missing\",\"instance\":\"/api/v1/accounts/" + ACCOUNT_ID + "\"}")));

        assertEquals(1,
                launcher.launch("accounts", "health", "--server", server, "--api-key", "ahm_test").exitCode());
        assertEquals(1, launcher.launch("accounts", "remove", "--server", server, "--api-key", "ahm_test", ACCOUNT_ID)
                .exitCode());
    }
}
