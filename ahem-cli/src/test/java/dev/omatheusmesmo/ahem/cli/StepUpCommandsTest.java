package dev.omatheusmesmo.ahem.cli;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.any;
import static com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
class StepUpCommandsTest {

    private static final String ID = "22222222-2222-2222-2222-222222222222";
    private static final String CODE = "123456";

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
    void clean() {
        wiremock.resetMappings();
        wiremock.resetRequests();
        wiremock.stubFor(any(anyUrl()).atPriority(5).willReturn(aResponse().withStatus(403)
                .withHeader("Content-Type", "application/problem+json")
                .withBody("{\"type\":\"urn:ahem:problem:step-up-required\","
                        + "\"title\":\"Step-up authentication required\",\"status\":403,"
                        + "\"detail\":\"Step-up authentication required.\"}")));
        wiremock.stubFor(get(urlPathEqualTo("/api/v1/series/launch"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json")
                        .withBody("{\"id\":\"" + ID + "\",\"slug\":\"launch\",\"title\":\"Launch\","
                                + "\"timezone\":\"UTC\"}")));
        wiremock.stubFor(get(urlPathEqualTo("/api/v1/publications"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json")
                        .withBody("{\"items\":[],\"nextCursor\":null}")));
    }

    @Test
    void bulkApprovalNamesTheOptionAndSendsTheCode(QuarkusMainLauncher launcher) {
        assertStepUp(launcher, "pub", "approve", "--series", "launch", "--yes");
    }

    @Test
    void keyCreationNamesTheOptionAndSendsTheCode(QuarkusMainLauncher launcher) {
        assertStepUp(launcher, "keys", "create", "--name", "ci", "--roles", "approver");
    }

    @Test
    void keyRevocationNamesTheOptionAndSendsTheCode(QuarkusMainLauncher launcher) {
        assertStepUp(launcher, "keys", "revoke", ID);
    }

    @Test
    void accountRemovalNamesTheOptionAndSendsTheCode(QuarkusMainLauncher launcher) {
        assertStepUp(launcher, "accounts", "remove", ID);
    }

    @Test
    void sessionRevocationNamesTheOptionAndSendsTheCode(QuarkusMainLauncher launcher) {
        assertStepUp(launcher, "sessions", "revoke", ID);
    }

    private static void assertStepUp(QuarkusMainLauncher launcher, String... command) {
        LaunchResult refused = launcher.launch(arguments(command));

        assertEquals(3, refused.exitCode(), refused::getErrorOutput);
        assertTrue(refused.getErrorOutput().contains("--totp"), refused::getErrorOutput);
        assertFalse(wiremock.findAll(anyRequestedFor(anyUrl())).stream()
                .anyMatch(request -> request.containsHeader("X-Ahem-Totp")));

        wiremock.resetRequests();
        wiremock.stubFor(any(anyUrl()).atPriority(1).withHeader("X-Ahem-Totp", equalTo(CODE))
                .willReturn(aResponse().withStatus(400).withHeader("Content-Type", "application/problem+json")
                        .withBody("{\"title\":\"Code received\",\"status\":400}")));
        String[] withCode = arguments(command);
        List<String> accepted = new ArrayList<>(List.of(withCode));
        accepted.add("--totp");
        accepted.add(CODE);
        LaunchResult sent = launcher.launch(accepted.toArray(String[]::new));

        assertTrue(sent.getErrorOutput().contains("Code received"), sent::getErrorOutput);
        assertFalse(sent.getErrorOutput().contains(CODE), sent::getErrorOutput);
    }

    private static String[] arguments(String... command) {
        List<String> all = new ArrayList<>(List.of(command));
        all.addAll(List.of("--server", server, "--api-key", "ahm_test"));
        return all.toArray(String[]::new);
    }
}
