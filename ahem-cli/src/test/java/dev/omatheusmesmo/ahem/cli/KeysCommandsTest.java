package dev.omatheusmesmo.ahem.cli;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.delete;
import static com.github.tomakehurst.wiremock.client.WireMock.deleteRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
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

import dev.omatheusmesmo.ahem.api.ApiKeyCreateRequest;
import io.hyperfoil.tools.jjq.mapper.JqMapper;
import io.quarkus.test.junit.main.LaunchResult;
import io.quarkus.test.junit.main.QuarkusMainLauncher;
import io.quarkus.test.junit.main.QuarkusMainTest;

@QuarkusMainTest
class KeysCommandsTest {

    private static final JqMapper MAPPER = JqMapper.create();
    private static final String KEY_ID = "22222222-2222-2222-2222-222222222222";

    private static WireMockServer wiremock;
    private static String server;

    record CreatedKey(String id, String name, String prefix, String roles, String key) {
    }

    record KeyRow(String id, String name, String prefix, String roles) {
    }

    record Revoked(String revoked, boolean ok) {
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

    @Test
    void createListAndRevokeKeys(QuarkusMainLauncher launcher) {
        wiremock.stubFor(post(urlPathEqualTo("/api/v1/api-keys"))
                .withHeader("Authorization", equalTo("Bearer ahm_admin"))
                .willReturn(aResponse().withStatus(201).withHeader("Content-Type", "application/json")
                        .withBody("{\"id\":\"" + KEY_ID + "\",\"name\":\"ci\",\"prefix\":\"ahm_ci\","
                                + "\"roles\":[\"editor\",\"reader\"],\"createdAt\":\"2026-12-20T10:00:00Z\","
                                + "\"key\":\"ahm_secret\"}")));
        wiremock.stubFor(get(urlPathEqualTo("/api/v1/api-keys"))
                .withQueryParam("page", equalTo("0"))
                .withQueryParam("size", equalTo("20"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json")
                        .withBody("[{\"id\":\"" + KEY_ID + "\",\"name\":\"ci\",\"prefix\":\"ahm_ci\","
                                + "\"roles\":[\"editor\",\"reader\"],\"createdAt\":\"2026-12-20T10:00:00Z\","
                                + "\"lastUsedAt\":null,\"revokedAt\":null}]")));
        wiremock.stubFor(delete(urlPathEqualTo("/api/v1/api-keys/" + KEY_ID))
                .willReturn(aResponse().withStatus(204)));

        LaunchResult created = launcher.launch("keys", "create", "--server", server, "--api-key", "ahm_admin",
                "--name", "ci", "--roles", "reader,editor");
        LaunchResult list = launcher.launch("keys", "list", "--server", server, "--api-key", "ahm_admin");
        LaunchResult revoke = launcher.launch("keys", "revoke", "--server", server, "--api-key", "ahm_admin", KEY_ID);

        assertEquals(0, created.exitCode(), created::getErrorOutput);
        CreatedKey key = MAPPER.fromJson(created.getOutput(), CreatedKey.class);
        assertEquals("ahm_secret", key.key());
        assertEquals("editor,reader", key.roles());
        var createRequests = wiremock.findAll(postRequestedFor(urlPathEqualTo("/api/v1/api-keys")));
        assertEquals(1, createRequests.size());
        ApiKeyCreateRequest request = MAPPER.fromJson(createRequests.getFirst().getBodyAsString(),
                ApiKeyCreateRequest.class);
        assertEquals("ci", request.name());
        assertTrue(request.roles().contains("reader"));
        assertTrue(request.roles().contains("editor"));

        assertEquals(0, list.exitCode(), list::getErrorOutput);
        KeyRow[] rows = MAPPER.fromJson(list.getOutput(), KeyRow[].class);
        assertEquals(1, rows.length);
        assertEquals(KEY_ID, rows[0].id());
        wiremock.verify(1, getRequestedFor(urlPathEqualTo("/api/v1/api-keys")));

        assertEquals(0, revoke.exitCode(), revoke::getErrorOutput);
        assertTrue(MAPPER.fromJson(revoke.getOutput(), Revoked.class).ok());
        wiremock.verify(1, deleteRequestedFor(urlPathEqualTo("/api/v1/api-keys/" + KEY_ID)));
    }

    @Test
    void keysCommandsReportServerProblems(QuarkusMainLauncher launcher) {
        wiremock.stubFor(post(urlPathEqualTo("/api/v1/api-keys")).willReturn(aResponse().withStatus(403)
                .withHeader("Content-Type", "application/problem+json")
                .withBody("{\"type\":\"about:blank\",\"title\":\"Forbidden\",\"status\":403,"
                        + "\"detail\":\"Admin required\",\"instance\":\"/api/v1/api-keys\"}")));
        wiremock.stubFor(get(urlPathEqualTo("/api/v1/api-keys")).willReturn(aResponse().withStatus(403)
                .withHeader("Content-Type", "application/problem+json")
                .withBody("{\"type\":\"about:blank\",\"title\":\"Forbidden\",\"status\":403,"
                        + "\"detail\":\"Admin required\",\"instance\":\"/api/v1/api-keys\"}")));
        wiremock.stubFor(delete(urlPathEqualTo("/api/v1/api-keys/" + KEY_ID)).willReturn(aResponse().withStatus(404)
                .withHeader("Content-Type", "application/problem+json")
                .withBody("{\"type\":\"about:blank\",\"title\":\"Not Found\",\"status\":404,"
                        + "\"detail\":\"Missing\",\"instance\":\"/api/v1/api-keys/" + KEY_ID + "\"}")));

        LaunchResult createFail = launcher.launch("keys", "create", "--server", server, "--api-key", "ahm_test",
                "--name", "ci", "--roles", "reader");
        LaunchResult listFail = launcher.launch("keys", "list", "--server", server, "--api-key", "ahm_test");
        LaunchResult revokeFail = launcher.launch("keys", "revoke", "--server", server, "--api-key", "ahm_test",
                KEY_ID);

        assertEquals(3, createFail.exitCode());
        assertEquals(403, MAPPER.fromJson(createFail.getErrorOutput(), ErrorOutput.class).status());
        assertEquals(3, listFail.exitCode());
        assertEquals(1, revokeFail.exitCode());
        assertEquals(404, MAPPER.fromJson(revokeFail.getErrorOutput(), ErrorOutput.class).status());
    }

    @Test
    void listAndRevokeWebSessions(QuarkusMainLauncher launcher) {
        wiremock.stubFor(get(urlPathEqualTo("/api/v1/admin/sessions"))
                .withQueryParam("page", equalTo("0"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json")
                        .withBody("[{\"id\":\"" + KEY_ID + "\",\"userId\":\"" + KEY_ID + "\","
                                + "\"username\":\"admin\",\"createdAt\":\"2026-12-20T10:00:00Z\","
                                + "\"lastSeenAt\":\"2026-12-20T11:00:00Z\",\"signInAddress\":\"192.0.2.1\","
                                + "\"lastSeenAddress\":\"192.0.2.2\",\"userAgent\":\"Firefox\"}]")));
        wiremock.stubFor(delete(urlPathEqualTo("/api/v1/admin/sessions/" + KEY_ID))
                .willReturn(aResponse().withStatus(204)));

        LaunchResult list = launcher.launch("sessions", "list", "--server", server, "--api-key", "ahm_admin");
        LaunchResult revoke = launcher.launch("sessions", "revoke", "--server", server, "--api-key", "ahm_admin",
                "--totp", "000000", KEY_ID);

        assertEquals(0, list.exitCode(), list::getErrorOutput);
        assertTrue(list.getOutput().contains("192.0.2.2"), list.getOutput());
        assertEquals(0, revoke.exitCode(), revoke::getErrorOutput);
        wiremock.verify(1, deleteRequestedFor(urlPathEqualTo("/api/v1/admin/sessions/" + KEY_ID))
                .withHeader("X-Ahem-Totp", equalTo("000000")));
    }
}
