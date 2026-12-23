package dev.omatheusmesmo.ahem.cli;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.any;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.delete;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.put;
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
import com.github.tomakehurst.wiremock.client.MappingBuilder;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;

import io.quarkus.test.junit.main.LaunchResult;
import io.quarkus.test.junit.main.QuarkusMainLauncher;
import io.quarkus.test.junit.main.QuarkusMainTest;

@QuarkusMainTest
class AdminUsersCommandsTest {

    private static final String ID = "22222222-2222-2222-2222-222222222222";
    private static final String USER = "{\"id\":\"" + ID + "\",\"username\":\"bob\",\"status\":\"DISABLED\"}";
    private static final String INVITATION = "{\"id\":\"" + ID + "\",\"email\":\"bob@example.com\","
            + "\"role\":\"editor\",\"state\":\"PENDING\",\"link\":\"https://ahem.invalid/invite/made-up\"}";
    private static final String APP = "{\"network\":\"x\",\"clientId\":\"my-client\"}";
    private static final Path SECRET_FILE = Path.of("target/cli-test/client-secret").toAbsolutePath();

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
        Files.createDirectories(SECRET_FILE.getParent());
        Files.writeString(SECRET_FILE, "made-up-secret\n");
    }

    private static void answer(MappingBuilder request, String body) {
        wiremock.stubFor(request.withHeader("Authorization", equalTo("Bearer ahm_admin")).willReturn(okJson(body)));
    }

    private static LaunchResult run(QuarkusMainLauncher launcher, String... command) {
        List<String> all = new ArrayList<>(List.of(command));
        all.addAll(List.of("--server", server, "--api-key", "ahm_admin"));
        return launcher.launch(all.toArray(String[]::new));
    }

    private static String ok(LaunchResult result) {
        assertEquals(0, result.exitCode(), result::getErrorOutput);
        return result.getOutput();
    }

    @Test
    void listsDisablesAndEnablesUsers(QuarkusMainLauncher launcher) {
        answer(get(urlPathEqualTo("/api/v1/admin/users")), "[" + USER + "]");
        answer(post(urlPathEqualTo("/api/v1/admin/users/" + ID + "/disable"))
                .withHeader("X-Ahem-Totp", equalTo("123456")), USER);
        answer(post(urlPathEqualTo("/api/v1/admin/users/" + ID + "/enable")), USER);

        assertTrue(ok(run(launcher, "admin", "users", "list")).contains("\"username\":\"bob\""));
        assertTrue(ok(run(launcher, "admin", "users", "disable", ID, "--totp", "123456")).contains(ID));
        assertTrue(ok(run(launcher, "admin", "users", "enable", ID)).contains(ID));
    }

    @Test
    void createsListsAndRevokesInvitations(QuarkusMainLauncher launcher) {
        answer(post(urlPathEqualTo("/api/v1/admin/invitations"))
                .withRequestBody(equalToJson("{\"email\":\"bob@example.com\",\"role\":\"editor\"}")), INVITATION);
        answer(get(urlPathEqualTo("/api/v1/admin/invitations")), "[" + INVITATION + "]");
        wiremock.stubFor(delete(urlPathEqualTo("/api/v1/admin/invitations/" + ID))
                .willReturn(aResponse().withStatus(204)));

        assertTrue(ok(run(launcher, "admin", "invitations", "create", "--email", "bob@example.com", "--role",
                "editor")).contains("/invite/made-up"));
        String listed = ok(run(launcher, "admin", "invitations", "list"));
        assertTrue(listed.contains("PENDING"), listed);
        assertFalse(listed.contains("/invite/"), listed);
        assertTrue(ok(run(launcher, "admin", "invitations", "revoke", ID)).contains("\"ok\":true"));
        assertEquals(2, run(launcher, "admin", "invitations", "create", "--email", "bob@example.com", "--role",
                "admin").exitCode());
    }

    @Test
    void sendsTheClientSecretFromAFileAndNeverPrintsIt(QuarkusMainLauncher launcher) {
        answer(put(urlPathEqualTo("/api/v1/me/network-apps/x")).withRequestBody(
                equalToJson("{\"clientId\":\"my-client\",\"clientSecret\":\"made-up-secret\"}")), APP);
        answer(get(urlPathEqualTo("/api/v1/me/network-apps")), "[" + APP + "]");
        wiremock.stubFor(delete(urlPathEqualTo("/api/v1/me/network-apps/x"))
                .willReturn(aResponse().withStatus(204)));

        LaunchResult set = run(launcher, "me", "network-apps", "set", "x", "--client-id", "my-client",
                "--client-secret-file", SECRET_FILE.toString(), "--verbose");

        assertFalse(ok(set).contains("made-up-secret"));
        assertFalse(set.getErrorOutput().contains("made-up-secret"), set::getErrorOutput);
        assertTrue(ok(run(launcher, "me", "network-apps", "list")).contains("my-client"));
        assertTrue(ok(run(launcher, "me", "network-apps", "remove", "x")).contains("\"ok\":true"));
    }

    @Test
    void reportsTheProblemOfTheServer(QuarkusMainLauncher launcher) {
        wiremock.stubFor(any(anyUrl()).willReturn(aResponse().withStatus(403)
                .withHeader("Content-Type", "application/problem+json")
                .withBody("{\"title\":\"Forbidden\",\"status\":403,\"detail\":\"Not an instance administrator\","
                        + "\"instance\":\"/api/v1/admin/users\"}")));

        LaunchResult result = run(launcher, "admin", "users", "list");

        assertEquals(3, result.exitCode());
        assertTrue(result.getErrorOutput().contains("Not an instance administrator"), result::getErrorOutput);
        assertTrue(result.getErrorOutput().contains("/api/v1/admin/users"), result::getErrorOutput);
        assertFalse(result.getErrorOutput().contains("\tat "), result::getErrorOutput);
    }
}
