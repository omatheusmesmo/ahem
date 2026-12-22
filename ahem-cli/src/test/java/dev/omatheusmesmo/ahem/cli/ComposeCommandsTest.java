package dev.omatheusmesmo.ahem.cli;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.containing;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.put;
import static com.github.tomakehurst.wiremock.client.WireMock.putRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static org.junit.jupiter.api.Assertions.assertEquals;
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
import org.junit.jupiter.api.io.TempDir;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;

import io.quarkus.test.junit.main.LaunchResult;
import io.quarkus.test.junit.main.QuarkusMainLauncher;
import io.quarkus.test.junit.main.QuarkusMainTest;

@QuarkusMainTest
class ComposeCommandsTest {

    private static final String POST_ID = "11111111-1111-1111-1111-111111111111";
    private static final String X_ID = "22222222-2222-2222-2222-222222222222";
    private static final String LINKEDIN_ID = "33333333-3333-3333-3333-333333333333";
    private static final String SECOND_LINKEDIN_ID = "44444444-4444-4444-4444-444444444444";
    private static final String COMPOSITION = "/api/v1/posts/" + POST_ID + "/composition";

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
    void stubs() {
        wiremock.resetMappings();
        wiremock.resetRequests();
        page("/api/v1/series/launch/posts",
                "[{\"id\":\"" + POST_ID + "\",\"seriesId\":\"" + POST_ID + "\",\"ordinal\":1,\"slug\":\"intro\","
                        + "\"title\":\"Intro\",\"plannedDate\":null}]");
        page("/api/v1/accounts", "[" + account(X_ID, "x", "ahem") + "," + account(LINKEDIN_ID, "linkedin", "me")
                + "]");
        wiremock.stubFor(get(urlPathEqualTo("/api/v1/series/launch"))
                .willReturn(json(200, "{\"id\":\"" + POST_ID + "\",\"slug\":\"launch\",\"title\":\"Launch\","
                        + "\"timezone\":\"America/Sao_Paulo\"}")));
    }

    private static void page(String path, String first) {
        wiremock.stubFor(get(urlPathEqualTo(path)).withQueryParam("page", equalTo("0"))
                .willReturn(json(200, first)));
        wiremock.stubFor(get(urlPathEqualTo(path)).withQueryParam("page", equalTo("1"))
                .willReturn(json(200, "[]")));
    }

    private static ResponseDefinitionBuilder json(int status, String body) {
        return aResponse().withStatus(status)
                .withHeader("Content-Type", status < 400 ? "application/json" : "application/problem+json")
                .withBody(body);
    }

    private static String account(String id, String network, String handle) {
        return "{\"id\":\"" + id + "\",\"network\":\"" + network + "\",\"externalId\":\"e\",\"handle\":\"" + handle
                + "\",\"displayName\":\"d\",\"status\":\"ACTIVE\",\"createdAt\":null,\"updatedAt\":null}";
    }

    private static String finding(String severity) {
        return "{\"severity\":\"" + severity + "\",\"accountId\":\"" + X_ID + "\",\"field\":\"text\","
                + "\"limit\":280,\"found\":300,\"excess\":20,\"message\":\"Too long: 300 of 280.\"}";
    }

    private static LaunchResult run(QuarkusMainLauncher launcher, String... args) {
        List<String> all = new ArrayList<>(List.of(args));
        all.addAll(List.of("--server", server, "--api-key", "ahm_test"));
        return launcher.launch(all.toArray(String[]::new));
    }

    @Test
    void dryRunPreviewsWithoutSavingAndKeepsTheTextAsTyped(QuarkusMainLauncher launcher) {
        wiremock.stubFor(post(urlPathEqualTo(COMPOSITION + "/preview"))
                .willReturn(json(200, "{\"publications\":[],\"findings\":[]}")));

        LaunchResult result = run(launcher, "post", "compose", "launch/intro", "--dry-run",
                "--text", "Hello, \"world\"\nsecond line", "--to", "x", "--to", "linkedin:@me",
                "--override", "x.text=@@quarkusio, hi; a|b", "--override", "x.single=true",
                "--schedule", "2030-01-02T10:00:00");

        assertEquals(0, result.exitCode(), result::getErrorOutput);
        wiremock.verify(0, putRequestedFor(urlPathMatching(".*")));
        wiremock.verify(postRequestedFor(urlPathEqualTo(COMPOSITION + "/preview"))
                .withHeader("Accept", containing("application/json"))
                .withRequestBody(equalToJson(
                        "{\"body\":\"Hello, \\\"world\\\"\\nsecond line\",\"targets\":["
                                + "{\"accountId\":\"" + X_ID + "\",\"scheduledAt\":\"2030-01-02T10:00-03:00\","
                                + "\"single\":true,\"override\":{\"text\":\"@quarkusio, hi; a|b\"}},"
                                + "{\"accountId\":\"" + LINKEDIN_ID + "\",\"scheduledAt\":\"2030-01-02T10:00-03:00\"}]}",
                        true, true)));
    }

    @Test
    void errorFindingsOfAPreviewExitWithFive(QuarkusMainLauncher launcher) {
        wiremock.stubFor(post(urlPathEqualTo(COMPOSITION + "/preview"))
                .willReturn(json(200, "{\"publications\":[],\"findings\":[" + finding("ERROR") + "]}")));

        LaunchResult result = run(launcher, "post", "compose", "launch/intro", "--dry-run", "--text", "long",
                "--to", "x", "--output", "table");

        assertEquals(5, result.exitCode(), result::getErrorOutput);
        assertTrue(result.getOutput().contains("x:ahem"), result::getOutput);
        assertTrue(result.getOutput().contains("280"), result::getOutput);
        assertTrue(result.getOutput().contains("Too long"), result::getOutput);
    }

    @Test
    void applySavesUploadsAndApplies(QuarkusMainLauncher launcher, @TempDir Path dir) throws IOException {
        Path image = Files.write(dir.resolve("a.png"), new byte[] { 1, 2, 3 });
        String asset = "55555555-5555-5555-5555-555555555555";
        wiremock.stubFor(post(urlPathEqualTo("/api/v1/media")).willReturn(json(201, "{\"id\":\"" + asset
                + "\",\"sha256\":\"00\",\"originalFilename\":\"a.png\",\"contentType\":\"image/png\","
                + "\"sizeBytes\":3}")));
        wiremock.stubFor(put(urlPathEqualTo(COMPOSITION)).willReturn(json(200,
                "{\"postId\":\"" + POST_ID + "\",\"body\":\"Hi\",\"aiGenerated\":false,\"media\":[],"
                        + "\"targets\":[],\"revision\":0}")));
        wiremock.stubFor(post(urlPathEqualTo(COMPOSITION + "/apply")).willReturn(json(200,
                "{\"created\":[{\"accountId\":\"" + X_ID + "\",\"publicationId\":\"" + POST_ID
                        + "\",\"reason\":null}],\"updated\":[],\"skipped\":[],\"refused\":[],\"findings\":[]}")));

        LaunchResult result = run(launcher, "post", "compose", "launch/intro", "--apply", "--text", "Hi",
                "--media", image.toString(), "--to", "x", "--override", "x.media=" + image);

        assertEquals(0, result.exitCode(), result::getErrorOutput);
        assertTrue(result.getOutput().contains("\"created\""), result::getOutput);
        wiremock.verify(1, postRequestedFor(urlPathEqualTo("/api/v1/media")));
        wiremock.verify(putRequestedFor(urlPathEqualTo(COMPOSITION)).withRequestBody(equalToJson(
                "{\"body\":\"Hi\",\"media\":[\"" + asset + "\"],\"targets\":[{\"accountId\":\"" + X_ID
                        + "\",\"override\":{\"media\":[\"" + asset + "\"]}}]}",
                true, true)));
        wiremock.verify(postRequestedFor(urlPathEqualTo(COMPOSITION + "/apply"))
                .withRequestBody(equalToJson("{\"onlyValid\":false}")));
    }

    @Test
    void blockedApplyPrintsTheFindingsAndExitsWithFive(QuarkusMainLauncher launcher) {
        wiremock.stubFor(post(urlPathEqualTo(COMPOSITION + "/apply")).willReturn(json(422,
                "{\"type\":\"about:blank\",\"title\":\"Composition refused\",\"status\":422,"
                        + "\"detail\":\"Errors\",\"instance\":\"" + COMPOSITION + "/apply\","
                        + "\"refused\":[{\"accountId\":\"" + X_ID + "\",\"publicationId\":null,"
                        + "\"reason\":\"error\"}],\"findings\":[" + finding("ERROR") + "]}")));

        LaunchResult result = run(launcher, "post", "compose", "launch/intro", "--apply");

        assertEquals(5, result.exitCode(), result::getErrorOutput);
        assertTrue(result.getOutput().contains("Too long: 300 of 280."), result::getOutput);
        assertTrue(result.getErrorOutput().contains("Composition refused"), result::getErrorOutput);
        wiremock.verify(0, putRequestedFor(urlPathMatching(".*")));
    }

    @Test
    void compositionGetPrintsSomethingComposeTakesBack(QuarkusMainLauncher launcher, @TempDir Path dir)
            throws IOException {
        wiremock.stubFor(get(urlPathEqualTo(COMPOSITION)).willReturn(json(200, "{\"postId\":\"" + POST_ID
                + "\",\"title\":null,\"body\":\"Base\",\"aiGenerated\":true,\"media\":[],\"targets\":["
                + "{\"accountId\":\"" + X_ID + "\",\"format\":\"X_POST\",\"scheduledAt\":\"2030-01-02T13:00:00Z\","
                + "\"single\":false,\"madeForKids\":null,\"override\":{\"title\":null,\"text\":\"T\","
                + "\"media\":null,\"items\":null}}],\"revision\":3}")));
        wiremock.stubFor(post(urlPathEqualTo(COMPOSITION + "/preview"))
                .willReturn(json(200, "{\"publications\":[],\"findings\":[]}")));

        LaunchResult stored = run(launcher, "post", "composition", "get", "launch/intro");
        assertEquals(0, stored.exitCode(), stored::getErrorOutput);
        Path file = Files.writeString(dir.resolve("composition.json"), stored.getOutput());

        LaunchResult result = run(launcher, "post", "compose", "launch/intro", "--dry-run", "--file",
                file.toString());

        assertEquals(0, result.exitCode(), result::getErrorOutput);
        wiremock.verify(postRequestedFor(urlPathEqualTo(COMPOSITION + "/preview")).withRequestBody(equalToJson(
                "{\"body\":\"Base\",\"aiGenerated\":true,\"targets\":[{\"accountId\":\"" + X_ID
                        + "\",\"format\":\"X_POST\",\"override\":{\"text\":\"T\"}}]}",
                true, true)));
    }

    @Test
    void usageMistakesStopBeforeAnythingIsSent(QuarkusMainLauncher launcher) {
        page("/api/v1/accounts", "[" + account(LINKEDIN_ID, "linkedin", "me") + ","
                + account(SECOND_LINKEDIN_ID, "linkedin", "company") + "]");

        LaunchResult titleOnly = run(launcher, "post", "compose", "launch/intro", "--title", "T");
        LaunchResult ambiguous = run(launcher, "post", "compose", "launch/intro", "--text", "a", "--to",
                "linkedin");
        LaunchResult unmatched = run(launcher, "post", "compose", "launch/intro", "--text", "a", "--to",
                "linkedin:me", "--override", "x.text=b");

        assertEquals(2, titleOnly.exitCode());
        assertEquals(2, ambiguous.exitCode());
        assertTrue(ambiguous.getErrorOutput().contains("linkedin:company"), ambiguous::getErrorOutput);
        assertEquals(2, unmatched.exitCode());
        wiremock.verify(0, anyRequestedFor(urlPathMatching(COMPOSITION + ".*")));
    }
}
