package dev.omatheusmesmo.ahem.cli;

import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;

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
class ProfileCommandsTest {

    private static final Path CONFIG = Path.of("target/cli-test/config.json");
    private static final Path PROFILES = Path.of("target/cli-test/profiles.json");
    private static final Path KEY_FILE = Path.of("target/cli-test/bob.key").toAbsolutePath();
    private static final JqMapper MAPPER = JqMapper.create();

    private static WireMockServer wiremock;
    private static String server;

    record Whoami(String username, String instanceRole, List<String> roles, String server, String profile) {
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
    void clean() throws IOException {
        wiremock.resetMappings();
        wiremock.resetRequests();
        Files.deleteIfExists(CONFIG);
        Files.deleteIfExists(PROFILES);
        Files.createDirectories(KEY_FILE.getParent());
        Files.writeString(KEY_FILE, "ahm_bob\n");
        answerAs("ahm_bob", "bob");
        answerAs("ahm_default", "alice");
    }

    private static void answerAs(String key, String username) {
        wiremock.stubFor(get(urlPathEqualTo("/api/v1/me")).withHeader("Authorization", equalTo("Bearer " + key))
                .willReturn(okJson("{\"id\":\"00000000-0000-0000-0000-000000000001\",\"username\":\"" + username
                        + "\",\"instanceRole\":\"USER\",\"roleCeiling\":\"editor\","
                        + "\"roles\":[\"reader\",\"editor\"]}")));
    }

    private static void storeDefaultAccount(QuarkusMainLauncher launcher) {
        LaunchResult stored = launcher.launch("auth", "set", "ahm_default", "--server", server);
        assertEquals(0, stored.exitCode(), stored::getErrorOutput);
    }

    private static LaunchResult saveBob(QuarkusMainLauncher launcher) {
        LaunchResult saved = launcher.launch("config", "profile", "set", "bob", "--server", server,
                "--api-key-file", KEY_FILE.toString());
        assertEquals(0, saved.exitCode(), saved::getErrorOutput);
        return saved;
    }

    private static ErrorOutput error(LaunchResult result) {
        return MAPPER.fromJson(result.getErrorOutput(), ErrorOutput.class);
    }

    @Test
    void aProfileActsAsItsOwnKeyAndNeverStoresIt(QuarkusMainLauncher launcher) throws IOException {
        storeDefaultAccount(launcher);
        saveBob(launcher);

        LaunchResult asBob = launcher.launch("whoami", "--profile", "bob");
        LaunchResult asDefault = launcher.launch("whoami");

        assertEquals(0, asBob.exitCode(), asBob::getErrorOutput);
        Whoami bob = MAPPER.fromJson(asBob.getOutput(), Whoami.class);
        assertEquals("bob", bob.username());
        assertEquals("bob", bob.profile());
        assertEquals(List.of("editor", "reader"), bob.roles());
        assertEquals("alice", MAPPER.fromJson(asDefault.getOutput(), Whoami.class).username());
        assertFalse(Files.readString(PROFILES).contains("ahm_"));
        assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(PROFILES)));
        LaunchResult listed = launcher.launch("config", "profile", "list");
        assertEquals(0, listed.exitCode(), listed::getErrorOutput);
        assertTrue(listed.getOutput().contains(KEY_FILE.toString()), listed::getOutput);
        assertFalse(listed.getOutput().contains("ahm_bob"), listed::getOutput);
    }

    @Test
    void aProfileWithoutItsKeyFailsInsteadOfUsingTheDefaultAccount(QuarkusMainLauncher launcher) {
        storeDefaultAccount(launcher);
        LaunchResult saved = launcher.launch("config", "profile", "set", "carol", "--server", server,
                "--api-key-env", "AHEM_TEST_UNSET_KEY");
        assertEquals(0, saved.exitCode(), saved::getErrorOutput);

        LaunchResult unset = launcher.launch("whoami", "--profile", "carol");
        LaunchResult unknown = launcher.launch("whoami", "--profile", "nobody");

        assertEquals(2, unset.exitCode());
        assertTrue(error(unset).detail().contains("AHEM_TEST_UNSET_KEY"), unset::getErrorOutput);
        assertEquals(2, unknown.exitCode());
        assertTrue(error(unknown).detail().contains("nobody"), unknown::getErrorOutput);
        assertTrue(wiremock.getAllServeEvents().isEmpty());
    }

    @Test
    void commandsThatChangeTheDefaultAccountRefuseAProfile(QuarkusMainLauncher launcher) throws IOException {
        storeDefaultAccount(launcher);
        saveBob(launcher);
        String before = Files.readString(CONFIG);

        assertEquals(2, launcher.launch("auth", "set", "ahm_other", "--profile", "bob").exitCode());
        assertEquals(2, launcher.launch("auth", "logout", "--profile", "bob").exitCode());
        assertEquals(2, launcher.launch("auth", "login", "--no-browser", "--profile", "bob").exitCode());
        assertEquals(2, launcher.launch("auth", "clear", "--profile", "bob").exitCode());
        assertEquals(2, launcher.launch("config", "set", "output", "table", "--profile", "bob").exitCode());

        assertEquals(before, Files.readString(CONFIG));
        assertTrue(wiremock.getAllServeEvents().isEmpty());
    }

    @Test
    void aFileOthersCanReadIsRefused(QuarkusMainLauncher launcher) throws IOException {
        saveBob(launcher);
        Files.setPosixFilePermissions(PROFILES, PosixFilePermissions.fromString("rw-r--r--"));

        LaunchResult used = launcher.launch("whoami", "--profile", "bob");
        LaunchResult listed = launcher.launch("config", "profile", "list");

        assertEquals(1, used.exitCode());
        assertTrue(error(used).detail().contains("chmod 600"), used::getErrorOutput);
        assertEquals(1, listed.exitCode());
        assertTrue(wiremock.getAllServeEvents().isEmpty());
    }

    @Test
    void theProxySectionStaysWithTheServerItWasWrittenFor(QuarkusMainLauncher launcher) throws IOException {
        Files.writeString(CONFIG, "{\"server\":\"http://ahem.invalid\",\"proxy\":{\"headers\":["
                + "{\"name\":\"X-Proxy-Token\",\"file\":\"" + KEY_FILE + "\"}]}}");
        saveBob(launcher);

        LaunchResult result = launcher.launch("whoami", "--profile", "bob");

        assertEquals(0, result.exitCode(), result::getErrorOutput);
        assertFalse(wiremock.getAllServeEvents().getFirst().getRequest().containsHeader("X-Proxy-Token"));
    }

    @Test
    void aKeyIsNeverAcceptedInPlaceOfAReference(QuarkusMainLauncher launcher) {
        assertEquals(2, launcher.launch("config", "profile", "set", "bob", "--server", server, "--api-key-env",
                "ahm_pasted").exitCode());
        assertEquals(2, launcher.launch("config", "profile", "set", "bob", "--server", server, "--api-key",
                "ahm_pasted").exitCode());
        assertEquals(2, launcher.launch("config", "profile", "set", "bob", "--server", server).exitCode());
        assertEquals(2, launcher.launch("config", "profile", "set", "bob", "--api-key-env", "BOB_KEY").exitCode());
        assertFalse(Files.exists(PROFILES));
    }

    @Test
    void profileVisitsIsStillItsOwnOption(QuarkusMainLauncher launcher) {
        LaunchResult result = launcher.launch("metrics", "set", "not-a-uuid", "--profile-visits", "x", "--server",
                server, "--api-key", "ahm_bob");

        assertEquals(2, result.exitCode());
        assertFalse(error(result).detail().contains("There is no profile"), result::getErrorOutput);
    }

    @Test
    void removingAProfileKeepsTheKeyFile(QuarkusMainLauncher launcher) {
        saveBob(launcher);

        LaunchResult removed = launcher.launch("config", "profile", "remove", "bob");

        assertEquals(0, removed.exitCode(), removed::getErrorOutput);
        assertTrue(Files.exists(KEY_FILE));
        assertEquals(2, launcher.launch("whoami", "--profile", "bob").exitCode());
    }
}
