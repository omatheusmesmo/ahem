package dev.omatheusmesmo.ahem.cli;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
class LockdownCommandsTest {

    private static final JqMapper MAPPER = JqMapper.create();
    private static final String STATE = "{\"active\":true,\"enteredAt\":\"2026-12-21T10:00:00Z\","
            + "\"enteredBy\":\"api-key:ops\"}";

    private static WireMockServer wiremock;
    private static String server;

    record State(boolean active, String enteredBy) {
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
    void stub() {
        wiremock.resetMappings();
        wiremock.resetRequests();
        wiremock.stubFor(post(urlPathEqualTo("/api/v1/admin/lockdown"))
                .withHeader("Authorization", equalTo("Bearer ahm_admin"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody(STATE)));
        wiremock.stubFor(get(urlPathEqualTo("/api/v1/admin/lockdown"))
                .withHeader("Authorization", equalTo("Bearer ahm_admin"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody(STATE)));
    }

    @Test
    void locksDownKeepingKeysUnlessAskedToRevokeThem(QuarkusMainLauncher launcher) {
        LaunchResult kept = launcher.launch("lockdown", "--server", server, "--api-key", "ahm_admin");
        LaunchResult revoked = launcher.launch("lockdown", "--revoke-keys", "--server", server, "--api-key",
                "ahm_admin");

        assertEquals(0, kept.exitCode(), kept::getErrorOutput);
        assertEquals(0, revoked.exitCode(), revoked::getErrorOutput);
        assertTrue(MAPPER.fromJson(kept.getOutput(), State.class).active());
        wiremock.verify(1, postRequestedFor(urlPathEqualTo("/api/v1/admin/lockdown"))
                .withRequestBody(equalToJson("{\"revokeApiKeys\":false}")));
        wiremock.verify(1, postRequestedFor(urlPathEqualTo("/api/v1/admin/lockdown"))
                .withRequestBody(equalToJson("{\"revokeApiKeys\":true}")));
    }

    @Test
    void statusOnlyReads(QuarkusMainLauncher launcher) {
        LaunchResult result = launcher.launch("lockdown", "--status", "--server", server, "--api-key", "ahm_admin");

        assertEquals(0, result.exitCode(), result::getErrorOutput);
        assertEquals("api-key:ops", MAPPER.fromJson(result.getOutput(), State.class).enteredBy());
        wiremock.verify(0, postRequestedFor(urlPathEqualTo("/api/v1/admin/lockdown")));
    }
}
