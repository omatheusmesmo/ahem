package dev.omatheusmesmo.ahem.cli;

import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.put;
import static com.github.tomakehurst.wiremock.client.WireMock.putRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;

import io.quarkus.test.junit.main.LaunchResult;
import io.quarkus.test.junit.main.QuarkusMainLauncher;
import io.quarkus.test.junit.main.QuarkusMainTest;

@QuarkusMainTest
class SettingsCommandsTest {

    private static final Path URL_FILE = Path.of("target/cli-test/webhook-url").toAbsolutePath();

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

    @BeforeEach
    void stub() throws IOException {
        wiremock.resetMappings();
        wiremock.resetRequests();
        Files.createDirectories(URL_FILE.getParent());
        Files.writeString(URL_FILE, "https://hooks.example.com/made-up\n");
    }

    private static void current(boolean webhook) {
        String body = "{\"xMonthlyBudgetUsd\":5,\"webhookConfigured\":" + webhook + "}";
        wiremock.stubFor(get(urlPathEqualTo("/api/v1/me/settings")).willReturn(okJson(body)));
        wiremock.stubFor(put(urlPathEqualTo("/api/v1/me/settings")).willReturn(okJson(body)));
    }

    private static LaunchResult run(QuarkusMainLauncher launcher, String... command) {
        List<String> all = new ArrayList<>(List.of("me", "settings"));
        all.addAll(List.of(command));
        all.addAll(List.of("--server", server, "--api-key", "ahm_test"));
        return launcher.launch(all.toArray(String[]::new));
    }

    @Test
    void aConfiguredWebhookIsNeverDroppedByChangingTheBudget(QuarkusMainLauncher launcher) {
        current(true);

        LaunchResult result = run(launcher, "set", "--x-monthly-budget", "10");

        assertEquals(2, result.exitCode(), result::getErrorOutput);
        assertTrue(result.getErrorOutput().contains("--remove-webhook"), result::getErrorOutput);
        wiremock.verify(0, putRequestedFor(urlPathEqualTo("/api/v1/me/settings")));
    }

    @Test
    void theBudgetIsKeptWhenOnlyTheWebhookChanges(QuarkusMainLauncher launcher) {
        current(false);

        LaunchResult result = run(launcher, "set", "--webhook-url-file", URL_FILE.toString());

        assertEquals(0, result.exitCode(), result::getErrorOutput);
        assertFalse(result.getOutput().contains("hooks.example.com"), result::getOutput);
        wiremock.verify(putRequestedFor(urlPathEqualTo("/api/v1/me/settings")).withRequestBody(equalToJson(
                "{\"xMonthlyBudgetUsd\":5,\"webhookUrl\":\"https://hooks.example.com/made-up\","
                        + "\"webhookSecret\":null}")));
    }

    @Test
    void showsAndRemoves(QuarkusMainLauncher launcher) {
        current(true);

        LaunchResult shown = run(launcher, "show");
        LaunchResult removed = run(launcher, "set", "--remove-webhook", "--no-x-budget");

        assertTrue(shown.getOutput().contains("\"webhookConfigured\":true"), shown::getOutput);
        assertEquals(0, removed.exitCode(), removed::getErrorOutput);
        wiremock.verify(putRequestedFor(urlPathEqualTo("/api/v1/me/settings")).withRequestBody(equalToJson(
                "{\"xMonthlyBudgetUsd\":null,\"webhookUrl\":null,\"webhookSecret\":null}")));
    }
}
