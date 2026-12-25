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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Instant;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import jakarta.inject.Inject;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.Timeout.ThreadMode;
import org.junit.jupiter.api.io.TempDir;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import com.github.tomakehurst.wiremock.matching.RequestPatternBuilder;

import dev.omatheusmesmo.ahem.cli.Settings.AuthMode;
import dev.omatheusmesmo.ahem.cli.Settings.OAuthSession;
import io.hyperfoil.tools.jjq.mapper.JqMapper;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
@Timeout(value = 90, unit = TimeUnit.SECONDS, threadMode = ThreadMode.SEPARATE_THREAD)
class SessionRefreshTest {

    private static final String TOKEN_PATH = "/oauth/token";
    private static final String INFO_PATH = "/api/v1/info";
    private static final String LOCK_HOLDER = """
            import java.nio.channels.FileChannel;
            import java.nio.file.Path;
            import java.nio.file.StandardOpenOption;

            public class LockHolder {
                public static void main(String[] args) throws Exception {
                    try (var channel = FileChannel.open(Path.of(args[0]), StandardOpenOption.WRITE)) {
                        channel.lock();
                        System.out.println("locked");
                        System.in.read();
                    }
                }
            }
            """;

    private static WireMockServer wiremock;
    private static String server;

    @Inject
    ApiGateway gateway;

    @Inject
    SettingsStore store;

    @Inject
    JqMapper mapper;

    private final ExecutorService commands = Executors.newFixedThreadPool(2);
    private Process holder;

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

    @BeforeEach
    @Timeout(value = 30, unit = TimeUnit.SECONDS, threadMode = ThreadMode.SEPARATE_THREAD)
    void storeAnExpiredSession() throws Exception {
        store.clear();
        wiremock.resetAll();
        wiremock.stubFor(get(urlPathEqualTo("/.well-known/oauth-authorization-server"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json")
                        .withBody("{\"token_endpoint\":\"" + server + TOKEN_PATH + "\"}")));
        store("aht_old", "ahr_old", "2020-01-01T00:00:00Z");
    }

    @AfterEach
    @Timeout(value = 30, unit = TimeUnit.SECONDS, threadMode = ThreadMode.SEPARATE_THREAD)
    void forgetTheSession() throws Exception {
        if (holder != null) {
            holder.destroyForcibly().waitFor(10, TimeUnit.SECONDS);
        }
        commands.shutdownNow();
        store.clear();
    }

    @Test
    void twoCommandsFromTheSameSessionRefreshOnce() throws Exception {
        wiremock.stubFor(post(urlPathEqualTo(TOKEN_PATH)).willReturn(aResponse().withFixedDelay(1500)
                .withHeader("Content-Type", "application/json")
                .withBody("{\"access_token\":\"aht_new\",\"refresh_token\":\"ahr_new\",\"expires_in\":900}")));
        Settings settings = sessionAtStart();

        Future<String> first = commands.submit(() -> authorizationOf(settings));
        awaitTokenRequest();
        Future<String> second = commands.submit(() -> authorizationOf(settings));

        assertEquals("Bearer aht_new", first.get(20, TimeUnit.SECONDS));
        assertEquals("Bearer aht_new", second.get(20, TimeUnit.SECONDS));
        wiremock.verify(1, postRequestedFor(urlPathEqualTo(TOKEN_PATH)));
        assertEquals("ahr_new", store.read().orElseThrow().refreshToken());
    }

    @Test
    void aSettingChangedDuringARefreshKeepsTheNewTokens() throws Exception {
        answerRefresh("ahr_old", "aht_new", "ahr_new", 900);
        CountDownLatch read = new CountDownLatch(1);
        CountDownLatch mayWrite = new CountDownLatch(1);
        Future<?> setting = commands.submit(() -> {
            store.update(stored -> {
                read.countDown();
                await(mayWrite);
                return stored.withDefaultSeries("weekly");
            });
            return null;
        });
        await(read);
        Future<String> command = commands.submit(() -> authorizationOf(sessionAtStart()));
        assertThrows(TimeoutException.class, () -> command.get(1, TimeUnit.SECONDS));

        mayWrite.countDown();

        setting.get(20, TimeUnit.SECONDS);
        assertEquals("Bearer aht_new", command.get(20, TimeUnit.SECONDS));
        StoredSettings stored = store.read().orElseThrow();
        assertEquals("aht_new", stored.accessToken());
        assertEquals("ahr_new", stored.refreshToken());
        assertEquals("weekly", stored.defaultSeries());
    }

    @Test
    void changesAndClearsTheFileWhenNothingElseHoldsTheSession() throws Exception {
        store.update(stored -> stored.withOutput("table"));
        store.update(stored -> stored.withDefaultSeries("weekly"));

        StoredSettings stored = store.read().orElseThrow();
        assertEquals("table", stored.output());
        assertEquals("weekly", stored.defaultSeries());
        assertEquals("ahr_old", stored.refreshToken());
        assertTrue(store.clear());
        assertFalse(store.clear());
    }

    @Test
    void laterCallsOfACommandUseTheTokenItRefreshed() throws Exception {
        answerRefresh("ahr_old", "aht_new", "ahr_new", 900);
        answerInfo();
        Settings settings = sessionAtStart();

        gateway.call(settings, AhemApi::info);
        gateway.call(settings, AhemApi::info);

        wiremock.verify(1, postRequestedFor(urlPathEqualTo(TOKEN_PATH)));
        wiremock.verify(2, infoRequestedWith("aht_new"));
    }

    @Test
    void refreshesAgainWhenTheTokenExpiresDuringACommand() throws Exception {
        answerRefresh("ahr_old", "aht_new", "ahr_new", 30);
        answerRefresh("ahr_new", "aht_newer", "ahr_newer", 900);
        answerInfo();
        Settings settings = sessionAtStart();

        gateway.call(settings, AhemApi::info);
        gateway.call(settings, AhemApi::info);
        gateway.call(settings, AhemApi::info);

        wiremock.verify(2, postRequestedFor(urlPathEqualTo(TOKEN_PATH)));
        wiremock.verify(1, infoRequestedWith("aht_new"));
        wiremock.verify(2, infoRequestedWith("aht_newer"));
    }

    @Test
    void refreshesTheCurrentTokenWhenTheServerRejectsTheOneItRefreshed() throws Exception {
        answerRefresh("ahr_old", "aht_new", "ahr_new", 900);
        answerRefresh("ahr_new", "aht_newer", "ahr_newer", 900);
        answerInfo();
        Settings settings = sessionAtStart();
        gateway.call(settings, AhemApi::info);
        rejectInfo("aht_new");

        gateway.call(settings, AhemApi::info);

        wiremock.verify(2, postRequestedFor(urlPathEqualTo(TOKEN_PATH)));
        wiremock.verify(1, postRequestedFor(urlPathEqualTo(TOKEN_PATH))
                .withRequestBody(containing("refresh_token=ahr_old")));
        wiremock.verify(1, infoRequestedWith("aht_newer"));
    }

    @Test
    void refreshesOnlyOnceMoreWhenTheServerKeepsRejecting() throws Exception {
        answerRefresh("ahr_old", "aht_new", "ahr_new", 900);
        answerRefresh("ahr_new", "aht_newer", "ahr_newer", 900);
        answerInfo();
        Settings settings = sessionAtStart();
        gateway.call(settings, AhemApi::info);
        rejectInfo("aht_new");
        rejectInfo("aht_newer");

        CliException failure = assertThrows(CliException.class, () -> gateway.call(settings, AhemApi::info));

        assertEquals(401, failure.status());
        wiremock.verify(2, postRequestedFor(urlPathEqualTo(TOKEN_PATH)));
    }

    @Test
    void waitsForAnotherProcessAndUsesTheSessionItStored(@TempDir Path directory) throws Exception {
        Settings settings = sessionAtStart();
        store.holdingSession(() -> null);
        Path source = Files.writeString(directory.resolve("LockHolder.java"), LOCK_HOLDER);
        holder = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                source.toString(), store.lockFile().toAbsolutePath().toString()).start();
        BufferedReader output = new BufferedReader(
                new InputStreamReader(holder.getInputStream(), StandardCharsets.UTF_8));
        assertEquals("locked", CompletableFuture.supplyAsync(() -> readLine(output)).get(60, TimeUnit.SECONDS));
        Future<String> command = commands.submit(() -> authorizationOf(settings));
        assertThrows(TimeoutException.class, () -> command.get(1, TimeUnit.SECONDS));

        writeAsTheHoldingProcess("aht_other", "ahr_other", "2099-01-01T00:00:00Z");
        holder.getOutputStream().close();

        assertEquals("Bearer aht_other", command.get(20, TimeUnit.SECONDS));
        wiremock.verify(0, postRequestedFor(urlPathEqualTo(TOKEN_PATH)));
    }

    @Test
    void doesNotBringBackASessionThatWasSignedOutMeanwhile() throws Exception {
        Settings settings = sessionAtStart();
        store.update(StoredSettings::clearOAuth);

        CliException failure = assertThrows(CliException.class, () -> authorizationOf(settings));

        assertEquals("OAuth session expired", failure.title());
        assertEquals(CliException.AUTHENTICATION, failure.exitCode());
        wiremock.verify(0, postRequestedFor(urlPathEqualTo(TOKEN_PATH)));
    }

    @Test
    void saysWhenTheGrantWasRevokedForReuse() {
        refuseWith("Refresh token reuse detected; grant revoked");

        CliException failure = assertThrows(CliException.class, () -> authorizationOf(sessionAtStart()));

        assertEquals("OAuth session revoked", failure.title());
        assertEquals("The server revoked the grant because a refresh token was used twice. "
                + "Run ahem auth login to sign in again", failure.detail());
        assertEquals(CliException.AUTHENTICATION, failure.exitCode());
        assertEquals(400, failure.status());
    }

    @Test
    void reportsAnExpiredRefreshTokenAsAnExpiredSession() {
        refuseWith("Refresh token is expired or revoked");

        CliException failure = assertThrows(CliException.class, () -> authorizationOf(sessionAtStart()));

        assertEquals("OAuth session expired", failure.title());
        assertEquals(400, failure.status());
    }

    @Test
    void createsTheLockFileForItsOwnerOnly() throws Exception {
        assumeTrue(OwnerOnlyFiles.supported(store.lockFile()));
        Files.deleteIfExists(store.lockFile());

        store.holdingSession(() -> null);

        assertEquals(store.configFile().resolveSibling("config.json.lock"), store.lockFile());
        assertEquals(PosixFilePermissions.fromString("rw-------"), Files.getPosixFilePermissions(store.lockFile()));
    }

    @Test
    void refreshesNothingWhenTheLockFileCannotBeOpened() throws Exception {
        Files.deleteIfExists(store.lockFile());
        Files.createDirectories(store.lockFile());
        try {
            CliException failure = assertThrows(CliException.class, () -> authorizationOf(sessionAtStart()));

            assertEquals("Cannot lock the configuration file", failure.title());
            wiremock.verify(0, postRequestedFor(urlPathEqualTo(TOKEN_PATH)));
        } finally {
            Files.delete(store.lockFile());
        }
    }

    private static void answerRefresh(String sent, String accessToken, String refreshToken, int expiresIn) {
        wiremock.stubFor(post(urlPathEqualTo(TOKEN_PATH))
                .withRequestBody(containing("refresh_token=" + sent + "&"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json")
                        .withBody("{\"access_token\":\"%s\",\"refresh_token\":\"%s\",\"expires_in\":%d}"
                                .formatted(accessToken, refreshToken, expiresIn))));
    }

    private static void answerInfo() {
        wiremock.stubFor(get(urlPathEqualTo(INFO_PATH))
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody("{}")));
    }

    private static void rejectInfo(String accessToken) {
        wiremock.stubFor(get(urlPathEqualTo(INFO_PATH))
                .withHeader("Authorization", equalTo("Bearer " + accessToken))
                .willReturn(aResponse().withStatus(401).withHeader("Content-Type", "application/problem+json")
                        .withBody("{\"title\":\"Unauthorized\",\"status\":401}")));
    }

    private static RequestPatternBuilder infoRequestedWith(String accessToken) {
        return getRequestedFor(urlPathEqualTo(INFO_PATH))
                .withHeader("Authorization", equalTo("Bearer " + accessToken));
    }

    private void refuseWith(String description) {
        wiremock.stubFor(post(urlPathEqualTo(TOKEN_PATH)).willReturn(aResponse().withStatus(400)
                .withHeader("Content-Type", "application/json")
                .withBody("{\"error\":\"invalid_grant\",\"error_description\":\"" + description + "\"}")));
    }

    private void store(String accessToken, String refreshToken, String expiresAt) throws CliException {
        store.update(stored -> stored.withOAuth(accessToken, refreshToken, expiresAt, "ahc_1", "editor"));
    }

    private void writeAsTheHoldingProcess(String accessToken, String refreshToken, String expiresAt)
            throws IOException {
        Files.write(store.configFile(), mapper.toJsonBytes(
                StoredSettings.empty().withOAuth(accessToken, refreshToken, expiresAt, "ahc_1", "editor")));
    }

    private Settings sessionAtStart() {
        OAuthSession session = new OAuthSession("aht_old", "ahr_old", Instant.parse("2020-01-01T00:00:00Z"), "ahc_1",
                "editor");
        return new Settings(server, "aht_old", AuthMode.OAUTH, session);
    }

    private String authorizationOf(Settings settings) throws CliException {
        return gateway.call(settings, (api, authorization) -> authorization);
    }

    private static void awaitTokenRequest() throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
        while (wiremock.findAll(postRequestedFor(urlPathEqualTo(TOKEN_PATH))).isEmpty()) {
            if (System.nanoTime() > deadline) {
                throw new AssertionError("The token endpoint was never called");
            }
            Thread.sleep(10);
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(20, TimeUnit.SECONDS)) {
                throw new AssertionError("The other command never got there");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private static String readLine(BufferedReader reader) {
        try {
            return reader.readLine();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
